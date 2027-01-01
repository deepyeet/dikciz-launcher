package org.fossify.home.dikciz

import org.json.JSONArray
import org.json.JSONObject

/**
 * App categories as first-class configuration (0.78.0).
 *
 * A category is a named membership list of launchable
 * components, independent of any placed widget: the native
 * `categories` widget renders every category from this list
 * (no manual tiles), `categoryManage` edits it over MCP, and
 * dragging an app between sections of the widget edits the
 * same membership. An app may belong to several categories;
 * "ungrouped" means that copy is in none of them. Members
 * are serialized target keys (PL-2.6 review): a work copy
 * is `pkg/cls#u<serial>`, the personal copy the bare
 * component, so both copies can be members.
 *
 * Configuration lives under `launcher.categories`. Absent
 * namespace means implicit categories derived from the enabled
 * app-group widgets in page order (pre-0.78 behaviour, zero
 * migration, category id = group widget id); the first
 * category write materialises that derived list plus the
 * mutation, after which the namespace is authoritative and
 * app-group tiles are legacy/manual only. Older builds
 * preserve the namespace verbatim and keep sectioning by
 * their app groups.
 */
internal data class DikcizAppCategory(
    val id: String,
    val title: String,
    val components: List<String> = emptyList(),
) {
    /** Member packages (redaction/search stay per package). */
    val packages: Set<String>
        get() = components.mapTo(mutableSetOf()) {
            it.substringBefore('/')
        }

    /** Member copies: serialized target keys. */
    val memberKeys: Set<String>
        get() = components.toSet()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("components", JSONArray(components))
}

internal data class DikcizCategoriesConfiguration(
    val categories: List<DikcizAppCategory> = emptyList(),
    /** True once a real category list exists in config. */
    val materialized: Boolean = false,
) {
    fun category(id: String): DikcizAppCategory? =
        categories.firstOrNull { it.id == id }

    companion object {
        const val MAXIMUM_CATEGORIES = 64
        const val MAXIMUM_COMPONENTS = 128
        const val MAXIMUM_TITLE_CHARACTERS = 120
        const val MAXIMUM_ID_CHARACTERS = 80
        const val MAXIMUM_COMPONENT_CHARACTERS = 512
    }
}

/** Copy identity of a member key: package + profile serial. */
internal fun dikcizCopyKey(component: String): String =
    component.substringBefore('/') + "#" +
        component.substringAfter("#u", "0")

internal object DikcizCategories {
    /**
     * Components with copy-level duplicates removed, first
     * occurrence kept. Legacy app-group widgets (the implicit
     * category source) were never validated copy-level, so a
     * group can carry the same copy twice under different
     * activities; materialising that verbatim made the first
     * classify write fail validation with "duplicate members"
     * (owner, 0.116.0).
     */
    fun dedupedComponents(
        components: List<String>,
    ): List<String> {
        // Keep the last occurrence: a live activity appended
        // after a stale twin is the entry that resolves.
        val lastIndex = components.withIndex()
            .associate { dikcizCopyKey(it.value) to it.index }
        return components.filterIndexed { index, component ->
            lastIndex[dikcizCopyKey(component)] == index
        }
    }

    /**
     * [category] with [component] as a member: a same-copy
     * stale entry is replaced by the live component, never
     * duplicated beside it.
     */
    fun withMember(
        category: DikcizAppCategory,
        component: String,
    ): DikcizAppCategory {
        val copy = dikcizCopyKey(component)
        val existing = category.components.indexOfFirst {
            dikcizCopyKey(it) == copy
        }
        return when {
            existing < 0 -> category.copy(
                components = category.components + component,
            )
            category.components[existing] == component -> category
            else -> category.copy(
                components = category.components.mapIndexed {
                        index, entry ->
                    if (index == existing) component else entry
                },
            )
        }
    }

    fun deduped(
        categories: List<DikcizAppCategory>,
    ): List<DikcizAppCategory> = categories.map { category ->
        val components = dedupedComponents(category.components)
        if (components == category.components) {
            category
        } else {
            category.copy(components = components)
        }
    }

    /**
     * The categories in effect: the materialised list, or the
     * implicit derivation from enabled app-group widgets (page
     * order, then widget order; the group widget id becomes
     * the category id so materialising keeps ids stable).
     */
    fun effective(
        configuration: HomeConfiguration,
    ): List<DikcizAppCategory> {
        if (configuration.categories.materialized) {
            return deduped(configuration.categories.categories)
        }
        return configuration.pages.flatMap { page ->
            page.widgets.filterIsInstance<AppGroupHomeWidget>()
                .filter { it.enabled }
                .map { widget ->
                    DikcizAppCategory(
                        id = widget.id,
                        title = widget.title,
                        components =
                            dedupedComponents(widget.components),
                    )
                }
        }
    }

    fun isMaterialized(configuration: HomeConfiguration): Boolean =
        configuration.categories.materialized

    /** Packages in at least one effective category. */
    fun groupedPackages(
        categories: List<DikcizAppCategory>,
    ): Set<String> =
        categories.flatMapTo(mutableSetOf()) { it.packages }

    /** Copies in at least one effective category. */
    fun groupedKeys(
        categories: List<DikcizAppCategory>,
    ): Set<String> =
        categories.flatMapTo(mutableSetOf()) { it.memberKeys }

    /**
     * Copy identities in at least one category. Membership is
     * copy-level (package + serial, any activity), so grouped
     * checks must compare copies, not exact component strings:
     * an app whose launcher activity changed is still grouped.
     */
    fun groupedCopyKeys(
        categories: List<DikcizAppCategory>,
    ): Set<String> = categories.flatMapTo(mutableSetOf()) {
        category -> category.components.map { dikcizCopyKey(it) }
    }

    /**
     * The configuration with [categories] as the materialised
     * list. Every write goes through here so the first write
     * materialises the implicit derivation it started from.
     */
    fun withCategories(
        configuration: HomeConfiguration,
        categories: List<DikcizAppCategory>,
    ): HomeConfiguration = configuration.copy(
        categories = DikcizCategoriesConfiguration(
            categories = deduped(categories),
            materialized = true,
        ),
    )

    /**
     * The existing category that already stands for the
     * taxonomy bucket [bucket]: the same title, else a
     * legacy title covering it (`Money` covers Finance).
     */
    fun covering(
        categories: List<DikcizAppCategory>,
        bucket: String,
    ): DikcizAppCategory? =
        categories.firstOrNull {
            it.title.trim().equals(bucket, ignoreCase = true)
        } ?: categories.firstOrNull {
            DikcizTaxonomy.legacyTitleEquivalent(it.title) == bucket
        }

    /** Slug id for a new category title, unique in [existing]. */
    fun newCategoryId(
        title: String,
        existing: List<DikcizAppCategory>,
    ): String {
        val base = title.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(DikcizCategoriesConfiguration.MAXIMUM_ID_CHARACTERS)
            .trim('-')
            .ifEmpty { "category" }
        val taken = existing.mapTo(mutableSetOf()) { it.id.lowercase() }
        if (base !in taken) return base
        var suffix = 2
        while ("$base-$suffix" in taken) suffix += 1
        return "$base-$suffix"
    }

    /**
     * Drag/menu move semantics (0.78.0): moving [component]
     * from [fromCategoryId] (null = top row or Ungrouped) to
     * [toCategoryId] (null = Ungrouped) removes it from the
     * source category and adds it to the target; other
     * memberships are kept. Dropping on Ungrouped from a
     * category removes only that membership; dropping on
     * Ungrouped from the top row removes every membership
     * (the app is being explicitly ungrouped). Returns the
     * new list, or null when nothing would change.
     */
    fun moved(
        categories: List<DikcizAppCategory>,
        component: String,
        fromCategoryId: String?,
        toCategoryId: String?,
    ): List<DikcizAppCategory>? {
        if (fromCategoryId != null && fromCategoryId == toCategoryId) return null
        var changed = false
        val next = categories.map { category ->
            var components = category.components
            val isSource = category.id == fromCategoryId ||
                (fromCategoryId == null && toCategoryId == null)
            if (isSource) {
                val kept = components.filterNot {
                    dikcizCopyKey(it) == dikcizCopyKey(component)
                }
                if (kept != components) changed = true
                components = kept
            }
            if (category.id == toCategoryId) {
                val updated = withMember(
                    category.copy(components = components),
                    component,
                ).components
                if (updated != components) changed = true
                components = updated
            }
            if (components == category.components) {
                category
            } else {
                category.copy(components = components)
            }
        }
        return if (changed) next else null
    }

    /**
     * Frecency order: pins first, then score, then label.
     * Decorated sort: pin, score and lowercased label are
     * computed once per item instead of per comparison. The
     * comparator keys and their precedence are unchanged, and
     * there is deliberately no final tiebreak — items equal on
     * all three keys keep their input order (stable sort),
     * exactly as the undecorated comparator ordered them.
     */
    fun <T> frecencyOrder(
        items: List<T>,
        packageName: (T) -> String,
        label: (T) -> String,
        scores: Map<String, Double>,
        pinIndexByPackage: Map<String, Int>,
    ): List<T> = items
        .map { item ->
            val pkg = packageName(item)
            FrecencyOrderKey(
                item = item,
                pinIndex = pinIndexByPackage[pkg] ?: Int.MAX_VALUE,
                score = scores[pkg] ?: 0.0,
                lowerLabel = label(item).lowercase(),
            )
        }
        .sortedWith(
            compareBy<FrecencyOrderKey<T>> { it.pinIndex }
                .thenByDescending { it.score }
                .thenBy { it.lowerLabel },
        )
        .map { it.item }

    private data class FrecencyOrderKey<T>(
        val item: T,
        val pinIndex: Int,
        val score: Double,
        val lowerLabel: String,
    )
}

internal object DikcizCategoriesCodec {
    const val CATEGORIES_KEY = "categories"
    private const val VERSION = 1
    private val KEYS = setOf("version", "categories")
    private val CATEGORY_KEYS = setOf("id", "title", "components")

    fun parseOptional(
        launcher: JSONObject,
        context: String,
    ): DikcizCategoriesConfiguration {
        if (!launcher.has(CATEGORIES_KEY)) {
            return DikcizCategoriesConfiguration()
        }
        val categoriesContext = "$context.$CATEGORIES_KEY"
        val document = launcher.opt(CATEGORIES_KEY) as? JSONObject
            ?: throw HomeConfigException(
                "$categoriesContext must be an object",
            )
        return parse(document, categoriesContext)
    }

    fun parse(
        document: JSONObject,
        context: String,
    ): DikcizCategoriesConfiguration {
        DikcizStrictJson.requireOnlyKeys(document, KEYS, context)
        DikcizStrictJson.requireVersion(document, context, VERSION)
        val categories = DikcizStrictJson.objectList(
            document, "categories", context,
            DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES,
        ).mapIndexed { index, category ->
            parseCategory(category, "$context.categories[$index]")
        }
        val configuration = DikcizCategoriesConfiguration(
            categories = categories,
            materialized = true,
        )
        validate(configuration, context)
        return configuration
    }

    fun parseCategory(
        document: JSONObject,
        context: String,
    ): DikcizAppCategory {
        DikcizStrictJson.requireOnlyKeys(document, CATEGORY_KEYS, context)
        val category = DikcizAppCategory(
            id = DikcizStrictJson.requireString(
                document, "id", context,
                DikcizCategoriesConfiguration.MAXIMUM_ID_CHARACTERS,
                DikcizStrictJson.ID_PATTERN,
            ),
            title = DikcizStrictJson.requireString(
                document, "title", context,
                DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS,
            ),
            components = DikcizStrictJson.stringList(
                document, "components", context,
                DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS,
                DikcizCategoriesConfiguration
                    .MAXIMUM_COMPONENT_CHARACTERS,
                DikcizStrictJson.COMPONENT_PATTERN,
            ),
        )
        validateCategory(category, context)
        return category
    }

    fun validateCategory(category: DikcizAppCategory, context: String) {
        DikcizStrictJson.validateText(
            category.id, "$context.id",
            DikcizCategoriesConfiguration.MAXIMUM_ID_CHARACTERS,
            DikcizStrictJson.ID_PATTERN,
        )
        DikcizStrictJson.validateText(
            category.title, "$context.title",
            DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS,
        )
        if (category.components.size >
            DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS
        ) {
            throw HomeConfigException(
                "$context.components must contain at most " +
                    "${DikcizCategoriesConfiguration.MAXIMUM_COMPONENTS} " +
                    "components",
            )
        }
        val members = mutableSetOf<String>()
        for (component in category.components) {
            DikcizStrictJson.validateText(
                component, "$context.components",
                DikcizCategoriesConfiguration
                    .MAXIMUM_COMPONENT_CHARACTERS,
                DikcizStrictJson.COMPONENT_PATTERN,
            )
            // Both copies may be members; the same copy
            // twice (same package and serial, any
            // activity) is a duplicate (PL-2.6 review).
            val copyKey = dikcizCopyKey(component)
            if (!members.add(copyKey)) {
                throw HomeConfigException(
                    "$context.components has duplicate members",
                )
            }
        }
    }

    fun validate(
        configuration: DikcizCategoriesConfiguration,
        context: String,
    ) {
        if (!configuration.materialized) {
            if (configuration.categories.isNotEmpty()) {
                throw HomeConfigException(
                    "$context is not materialised but carries categories",
                )
            }
            return
        }
        if (configuration.categories.size >
            DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES
        ) {
            throw HomeConfigException(
                "$context.categories must contain at most " +
                    "${DikcizCategoriesConfiguration.MAXIMUM_CATEGORIES} " +
                    "categories",
            )
        }
        val ids = mutableSetOf<String>()
        configuration.categories.forEachIndexed { index, category ->
            validateCategory(category, "$context.categories[$index]")
            if (!ids.add(category.id.lowercase())) {
                throw HomeConfigException(
                    "$context.categories has a case-insensitive " +
                        "duplicate id: ${category.id}",
                )
            }
        }
    }

    fun DikcizCategoriesConfiguration.toJson(): JSONObject =
        JSONObject()
            .put("version", VERSION)
            .put(
                "categories",
                JSONArray(categories.map { it.toJson() }),
            )

    /**
     * The categoriesList result document. Member labels are
     * resolved by the caller (installed catalogue); components
     * whose package is not installed stay listed so a
     * reinstall restores membership.
     */
    fun resultJson(
        configuration: HomeConfiguration,
        ungrouped: List<JSONObject>,
        ungroupedCount: Int,
        categories: List<DikcizAppCategory> =
            DikcizCategories.effective(configuration),
    ): JSONObject {
        return JSONObject()
            .put(
                "materialized",
                DikcizCategories.isMaterialized(configuration),
            )
            .put(
                "categories",
                JSONArray(categories.map { category ->
                    JSONObject()
                        .put("id", category.id)
                        .put("title", category.title)
                        .put(
                            "components",
                            JSONArray(category.components),
                        )
                        .put("memberCount", category.components.size)
                }),
            )
            .put("categoryCount", categories.size)
            .put("ungrouped", JSONArray(ungrouped))
            .put("ungroupedCount", ungroupedCount)
    }
}

/** One ungrouped app with its suggested category, if any. */
internal data class DikcizCategorySuggestion(
    val label: String,
    /** Serialized target key: work copies stay distinct. */
    val component: String,
    val packageName: String,
    val categoryId: String?,
    val categoryTitle: String?,
    /** Taxonomy bucket title when no existing category fits. */
    val suggestedNewCategory: String?,
    /**
     * Ordinal encoding of [tier] only
     * (100/85/80/75/60/45/40/0), kept for existing MCP consumers. Not a probability
     * and not calibrated; gaps carry no meaning.
     */
    val score: Int,
    /**
     * Ordinal strength word for [tier] only
     * (high/medium/low/none). Not a calibrated confidence.
     */
    val confidence: String,
    val reasons: List<String>,
    val tier: DikcizCategoryTierV2 = DikcizCategoryTierV2.NONE,
    /** See [DikcizCategoryVerdict.coUsed]; for the review badge only. */
    val coUsed: Boolean = false,
    /** C4: proposing client's name; null for classifier rows. */
    val agentClient: String? = null,
    /** C4: stored proposal row id; null for classifier rows. */
    val agentProposalId: String? = null,
) {
    /** The category this suggestion would add the app to. */
    val targetTitle: String?
        get() = categoryTitle ?: suggestedNewCategory
}

/**
 * What a batch of suggestions is computed from. [installed]
 * feeds the same-developer and app-graph links;
 * [blockedPackages] (hidden, archived, don't-learn) are
 * kept out of every link and category profile.
 */
internal class DikcizCategoryEvidenceSource(
    val classifier: DikcizCategoryClassifierV2,
    val signalsFor: (DikcizLaunchableApp) -> DikcizAppClassifierSignals =
        { DikcizAppFeatureExtractor.basicSignals(it) },
    val installed: List<DikcizLaunchableApp> = emptyList(),
    val graphNeighbors: Map<String, List<Pair<String, Double>>> =
        emptyMap(),
    val blockedPackages: Set<String> = emptySet(),
)

/**
 * Membership suggestions for ungrouped apps: a thin
 * adapter over [DikcizCategoryClassifierV2]. The
 * classifier names a leaf domain (or an existing category,
 * by member centroid); here the domain is projected onto
 * the owner's taxonomy axis (purpose when none is chosen)
 * and resolved to the existing category covering that
 * bucket, or proposed as a new category. Suggest-only:
 * nothing here writes.
 *
 * A per-membership pin, a dismissed suggestion or a
 * negative pin (DW-5 `excludedMemberships`) for the
 * (category, copy) pair suppresses the suggestion: the
 * owner already decided that membership, and the
 * classifier never proposes undoing a manual decision.
 * Matching is copy-level (package + profile serial), so a
 * decision recorded under a stale activity still holds.
 * For a proposed new category the pair is keyed by the
 * slug its creation would use.
 */
internal object DikcizCategorySuggester {
    fun suggest(
        ungrouped: List<DikcizLaunchableApp>,
        categories: List<DikcizAppCategory>,
        evidence: DikcizCategoryEvidenceSource,
        organization: DikcizCategoryOrganization =
            DikcizCategoryOrganization(),
        drawerOrganization: DikcizDrawerOrganization =
            DikcizDrawerOrganization(),
        memberApps: (DikcizAppCategory) -> List<DikcizLaunchableApp>,
    ): List<DikcizCategorySuggestion> {
        val axis = drawerOrganization.taxonomyAxis
            ?: DikcizTaxonomyAxis.Purpose
        // Peers, links and centroid profiles are built once
        // for the batch, not rebuilt per app.
        val context = context(categories, evidence, memberApps)
        return ungrouped.map { app ->
            val verdict = evidence.classifier.classify(
                app.serializedTargetKey,
                evidence.signalsFor(app),
                axis,
                context,
            )
            suggestion(
                app, verdict, axis, categories,
                organization, drawerOrganization,
            )
        }
    }

    private fun context(
        categories: List<DikcizAppCategory>,
        evidence: DikcizCategoryEvidenceSource,
        memberApps: (DikcizAppCategory) -> List<DikcizLaunchableApp>,
    ): DikcizClassificationContext {
        val blocked = evidence.blockedPackages
        val profiles = categories.map { category ->
            val resolved = memberApps(category)
                .filter { it.packageName !in blocked }
            val resolvedPackages = resolved
                .mapTo(mutableSetOf()) { it.packageName }
            category to resolved.map(evidence.signalsFor) +
                // Members that are not installed still name
                // the developer and the package words.
                category.packages
                    .filter { it !in blocked && it !in resolvedPackages }
                    .map { DikcizAppClassifierSignals(it, label = "") }
        }
        return DikcizClassificationContext(
            peers = evidence.installed
                .filter { it.packageName !in blocked }
                .associate {
                    it.serializedTargetKey to
                        evidence.classifier.appVerdict(
                            evidence.signalsFor(it),
                        )
                },
            graphNeighbors = evidence.graphNeighbors,
            centroids = DikcizMemberCentroid.prepare(profiles),
            megaVendors = evidence.classifier.model.megaVendors,
        )
    }

    private fun suggestion(
        app: DikcizLaunchableApp,
        verdict: DikcizCategoryVerdict,
        axis: DikcizTaxonomyAxis,
        categories: List<DikcizAppCategory>,
        organization: DikcizCategoryOrganization,
        drawerOrganization: DikcizDrawerOrganization,
    ): DikcizCategorySuggestion {
        val component = app.serializedTargetKey
        fun none(reasons: List<String> = emptyList()) =
            DikcizCategorySuggestion(
                label = app.label,
                component = component,
                packageName = app.packageName,
                categoryId = null,
                categoryTitle = null,
                suggestedNewCategory = null,
                score = 0,
                confidence = "none",
                reasons = reasons,
            )
        val bucket = verdict.domain
            ?.let { DikcizTaxonomy.project(it, axis) }
        val existing = verdict.categoryId
            ?.let { id -> categories.firstOrNull { it.id == id } }
            ?: bucket?.let { DikcizCategories.covering(categories, it) }
        val newCategory = if (existing == null) bucket else null
        if (existing == null && newCategory == null) return none()
        val targetId = existing?.id
            ?: DikcizCategories.newCategoryId(newCategory!!, categories)
        val decided = organization.isPinned(targetId, component) ||
            organization.isDismissed(targetId, component) ||
            drawerOrganization.isExcluded(targetId, component)
        if (decided) {
            return none(
                listOf(
                    "Suppressed by a pin, dismissal or exclusion",
                ),
            )
        }
        return DikcizCategorySuggestion(
            label = app.label,
            component = component,
            packageName = app.packageName,
            categoryId = existing?.id,
            categoryTitle = existing?.title,
            suggestedNewCategory = newCategory,
            score = verdict.tier.score,
            confidence = verdict.tier.confidence,
            reasons = verdict.reasons,
            tier = verdict.tier,
            coUsed = verdict.coUsed,
        )
    }
}
