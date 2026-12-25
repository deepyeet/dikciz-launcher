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

internal object DikcizCategories {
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
            return configuration.categories.categories
        }
        return configuration.pages.flatMap { page ->
            page.widgets.filterIsInstance<AppGroupHomeWidget>()
                .filter { it.enabled }
                .map { widget ->
                    DikcizAppCategory(
                        id = widget.id,
                        title = widget.title,
                        components = widget.components,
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
     * The configuration with [categories] as the materialised
     * list. Every write goes through here so the first write
     * materialises the implicit derivation it started from.
     */
    fun withCategories(
        configuration: HomeConfiguration,
        categories: List<DikcizAppCategory>,
    ): HomeConfiguration = configuration.copy(
        categories = DikcizCategoriesConfiguration(
            categories = categories,
            materialized = true,
        ),
    )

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
            if (isSource && component in components) {
                components = components.filterNot { it == component }
                changed = true
            }
            if (category.id == toCategoryId &&
                component !in components
            ) {
                components = components + component
                changed = true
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
            val copyKey = component.substringBefore('/') +
                "#" + component.substringAfter("#u", "0")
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

/**
 * Persisted fields of the native `categories` widget beyond
 * the unified options: `topCount` (top-frecency row size,
 * null = one row of the effective column count, 0 hides the
 * row) and `showSearch` (default true). Both omitted at
 * their defaults, like the suggestions widget fields.
 */
internal object DikcizCategoriesWidgetCodec {
    const val TOP_COUNT_KEY = "topCount"
    const val SHOW_SEARCH_KEY = "showSearch"
    const val MINIMUM_TOP_COUNT = 0
    const val MAXIMUM_TOP_COUNT = 16

    fun parseTopCount(json: JSONObject, context: String): Int? {
        if (!json.has(TOP_COUNT_KEY) || json.isNull(TOP_COUNT_KEY)) {
            return null
        }
        val value = json.opt(TOP_COUNT_KEY)
        if (value !is Number ||
            value.toLong().toDouble() != value.toDouble() ||
            value.toLong() !in
            MINIMUM_TOP_COUNT.toLong()..MAXIMUM_TOP_COUNT.toLong()
        ) {
            throw HomeConfigException(
                "$context.$TOP_COUNT_KEY must be " +
                    "$MINIMUM_TOP_COUNT through $MAXIMUM_TOP_COUNT, " +
                    "or null",
            )
        }
        return value.toInt()
    }

    fun parseShowSearch(json: JSONObject, context: String): Boolean {
        if (!json.has(SHOW_SEARCH_KEY)) return true
        val value = json.opt(SHOW_SEARCH_KEY)
        if (value !is Boolean) {
            throw HomeConfigException(
                "$context.$SHOW_SEARCH_KEY must be a boolean",
            )
        }
        return value
    }

    fun validate(widget: CategoriesHomeWidget, context: String) {
        if (widget.topCount != null &&
            widget.topCount !in MINIMUM_TOP_COUNT..MAXIMUM_TOP_COUNT
        ) {
            throw HomeConfigException(
                "$context.$TOP_COUNT_KEY must be " +
                    "$MINIMUM_TOP_COUNT through $MAXIMUM_TOP_COUNT",
            )
        }
    }

    fun write(json: JSONObject, widget: CategoriesHomeWidget) {
        widget.topCount?.let { json.put(TOP_COUNT_KEY, it) }
        if (!widget.showSearch) json.put(SHOW_SEARCH_KEY, false)
    }
}

/** One ungrouped app with its suggested category, if any. */
internal data class DikcizCategorySuggestion(
    val label: String,
    val component: String,
    val packageName: String,
    val categoryId: String?,
    val categoryTitle: String?,
    /** Canonical new-category title when no existing one fits. */
    val suggestedNewCategory: String?,
    val score: Int,
    val confidence: String,
    val reasons: List<String>,
)

/**
 * Membership suggestions for ungrouped apps (0.78.0): a local
 * heuristic over the app label, its package segments, the
 * existing category titles and their members' labels/packages,
 * plus a small curated lexicon for common category names. No
 * network, no usage data. Scoring: a lexicon hit against an
 * existing category title is strongest, then label/package
 * token overlap with the category's member profile; a lexicon
 * hit with no matching existing category suggests creating
 * that canonical category instead.
 */
internal object DikcizCategorySuggester {
    /** Canonical title -> label/package keywords. */
    private val LEXICON: Map<String, Set<String>> = mapOf(
        "Finance" to setOf(
            "bank", "banking", "wallet", "pay", "payment", "payments",
            "money", "finance", "financial", "invest", "investing",
            "stock", "stocks", "trading", "crypto", "bitcoin", "tax",
            "budget", "credit", "card", "loan", "insurance", "venmo",
            "paypal", "cash", "mint", "alipay", "amex", "capital",
            "progressive", "commbank", "wallet", "fidelity", "schwab", "chase",
            "wells", "fargo", "citi", "amex", "robinhood", "coinbase",
        ),
        // Password managers/authenticators are Security,
        // not Finance (1Password sat in Finance in the
        // hand-built groups) and not System: the keywords
        // live here only, so the suggester proposes
        // creating Security when no such category exists.
        "Security" to setOf(
            "security", "password", "passwords", "1password",
            "onepassword", "bitwarden", "lastpass", "dashlane",
            "keeper", "authenticator", "authy", "passkey",
            "passkeys", "vault", "vpn", "adguard",
        ),
        "Travel" to setOf(
            "travel", "flight", "flights", "hotel", "hotels", "airline",
            "airlines", "booking", "trip", "trips", "airbnb", "expedia",
            "united", "delta", "american", "southwest", "alaska",
            "marriott", "hilton", "hyatt", "maps", "navigation", "gps",
            "transit", "train", "bus", "uber", "lyft", "rental", "kakao",
            "gigsky", "esim", "parking", "park", "paybyphone",
            "mobilex", "amaysim", "zoox", "translate",
        ),
        "Shopping" to setOf(
            "shop", "shopping", "store", "amazon", "ebay", "walmart",
            "target", "costco", "etsy", "deal", "deals", "coupon",
            "coupons", "market", "marketplace", "retail", "grocery",
            "groceries", "instacart", "temu", "lowes", "homedepot",
            "harbor", "freight", "qfc", "safeway", "gasbuddy",
            "mcdonalds", "earnify", "shopper",
        ),
        "Food" to setOf(
            "food", "restaurant", "restaurants", "recipe", "recipes",
            "cooking", "kitchen", "doordash", "grubhub", "eats",
            "coffee", "starbucks", "pizza", "delivery", "dining",
            "yelp", "menu", "meituan",
        ),
        "Health" to setOf(
            "health", "fitness", "workout", "exercise", "running",
            "run", "sleep", "meditation", "medical", "doctor",
            "pharmacy", "period", "cycle", "weight", "steps",
            "strava", "fitbit", "myfitnesspal", "calm", "headspace",
            "oura", "therabody",
        ),
        "Media" to setOf(
            "music", "video", "videos", "movie", "movies", "tv",
            "streaming", "podcast", "podcasts", "radio", "spotify",
            "youtube", "netflix", "hulu", "disney", "hbo", "twitch",
            "audible", "books", "reading", "kindle", "news", "revanced",
            "snapseed", "recorder", "photos",
        ),
        "Games" to setOf(
            "game", "games", "gaming", "puzzle", "chess", "cards",
            "casino", "racing", "arcade", "steam", "xbox",
            "playstation", "nintendo",
        ),
        "Productivity" to setOf(
            "work", "office", "docs", "document", "documents",
            "spreadsheet", "sheets", "slides", "presentation",
            "email", "mail", "calendar", "meeting", "meetings",
            "zoom", "slack", "teams", "notion", "drive", "files",
            "notes", "note", "tasks", "todo", "productivity", "work",
            "fastmail", "gmail", "outlook", "keep", "obsidian",
            // Browser is a work tool, not System (Chrome
            // sat in System in the hand-built groups).
            "chrome", "browser", "firefox",
        ),
        "Social" to setOf(
            "social", "chat", "message", "messages", "messenger",
            "whatsapp", "telegram", "signal", "facebook", "instagram",
            "twitter", "reddit", "discord", "snapchat", "tiktok", "wechat",
            "groupme", "blind", "life360", "rednote", "contacts",
            "phone", "dialer",
            "threads", "dating",
        ),
        "System" to setOf(
            "system", "tools", "tool", "utility", "utilities",
            "calculator", "clock", "alarm", "weather",
            "flashlight", "scanner", "qr", "settings",
            "backup", "cleaner", "battery", "play", "store",
            "pixel", "buds", "safety", "find", "device", "one",
            "google", "search", "launcher", "shizuku",
            "ashell", "obdlink", "battery", "monitor",
        ),
        "AI" to setOf(
            "ai", "gemini", "claude", "chatgpt", "gpt", "copilot",
            "perplexity", "assistant", "muse", "bard", "llm",
            "chatbot", "anthropic", "openai",
        ),
        "Dev" to setOf(
            "dev", "developer", "code", "coding", "terminal",
            "termux", "ssh", "github", "git", "tailscale",
            "adguard", "davx", "syncthing", "server", "docker",
            "linux", "shell", "console", "api", "debug",
        ),
        "Home" to setOf(
            "home", "smart", "thermostat", "lights", "lighting",
            "camera", "cameras", "security", "doorbell", "lock",
            "locks", "garage", "ecobee", "nest", "ring", "hue", "lutron", "myq", "schlage",
            "unifi", "wifiman", "anker", "bhyve", "tile", "xfinity",
            "adt", "depstech", "soundbar", "fridge",
            "alexa",
        ),
        "Auto" to setOf(
            "auto", "car", "cars", "vehicle", "driving", "parking",
            "gas", "fuel", "ev", "charging", "tesla", "honda",
            "subaru", "toyota",
        ),
        "Kids" to setOf(
            "kids", "kid", "children", "child", "baby", "family",
            "school", "learning", "education", "abc", "story",
            "stories",
        ),
        "Photos" to setOf(
            "photo", "photos", "camera", "gallery", "image",
            "images", "editor", "editing", "video", "filter",
            "filters", "instagram",
        ),
    )

    private val STOP_TOKENS = setOf(
        "app", "apps", "android", "mobile", "com", "org", "net",
        "io", "co", "the", "and", "for", "free", "pro", "plus",
        "lite", "beta", "google", "samsung", "microsoft", "meta",
        "main", "activity", "launcher",
    )

    fun tokens(text: String): Set<String> =
        text.lowercase()
            // Split digit/letter boundaries too, so
            // "1password" yields "password" (it previously
            // tokenized as one opaque word and matched no
            // keyword at all).
            .replace(Regex("([0-9])([a-z])"), "$1 $2")
            .replace(Regex("([a-z])([0-9])"), "$1 $2")
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in STOP_TOKENS }
            .toSet()

    private fun packageTokens(packageName: String): Set<String> =
        packageName.split('.')
            .flatMap { segment ->
                // Split camelCase / digit boundaries in a segment.
                segment.replace(
                    Regex("([a-z])([A-Z])"), "$1 $2",
                ).split(' ')
            }
            .flatMap { tokens(it) }
            .toSet()

    /**
     * Suggests a category for each app in [ungrouped].
     * [memberApps] resolves a category's member components to
     * (label, packageName) for the profile; unresolved members
     * still contribute their package tokens.
     */
    fun suggest(
        ungrouped: List<DikcizLaunchableApp>,
        categories: List<DikcizAppCategory>,
        memberApps: (DikcizAppCategory) -> List<DikcizLaunchableApp>,
    ): List<DikcizCategorySuggestion> {
        // Per-category token profile from title + members.
        val profiles = categories.map { category ->
            val titleTokens = tokens(category.title)
            val memberTokens = mutableSetOf<String>()
            for (member in memberApps(category)) {
                memberTokens += tokens(member.label)
                memberTokens += packageTokens(
                    member.packageName,
                )
            }
            for (component in category.components) {
                memberTokens += packageTokens(
                    component.substringBefore('/'),
                )
            }
            CategoryProfile(category, titleTokens, memberTokens)
        }
        // Lexicon titles an existing category already covers:
        // title token overlap with the canonical name or its
        // keywords (e.g. "Money" covers Finance).
        val coveredLexicon = mutableMapOf<String, DikcizAppCategory>()
        for ((canonical, keywords) in LEXICON) {
            val canonicalTokens = tokens(canonical) + keywords
            val match = profiles.firstOrNull { profile ->
                profile.titleTokens.any { it in canonicalTokens }
            }
            if (match != null) {
                coveredLexicon[canonical] = match.category
            }
        }
        return ungrouped.map { app ->
            suggestOne(app, profiles, coveredLexicon)
        }
    }

    private data class CategoryProfile(
        val category: DikcizAppCategory,
        val titleTokens: Set<String>,
        val memberTokens: Set<String>,
    )

    private fun suggestOne(
        app: DikcizLaunchableApp,
        profiles: List<CategoryProfile>,
        coveredLexicon: Map<String, DikcizAppCategory>,
    ): DikcizCategorySuggestion {
        val labelTokens = tokens(app.label)
        val appPackageTokens = packageTokens(app.packageName)
        val appTokens = labelTokens + appPackageTokens
        // Lexicon hits: canonical -> matched keywords.
        val lexiconHits = LEXICON.mapNotNull { (canonical, keywords) ->
            val matched = keywords intersect appTokens
            if (matched.isEmpty()) null else canonical to matched
        }.sortedByDescending { it.second.size }

        var best: CategoryProfile? = null
        var bestScore = 0
        var bestReasons = emptyList<String>()
        for (profile in profiles) {
            var score = 0
            val reasons = mutableListOf<String>()
            val titleHits = profile.titleTokens intersect appTokens
            if (titleHits.isNotEmpty()) {
                score += 4 * titleHits.size
                reasons += "label/package matches category title " +
                    titleHits.sorted().joinToString()
            }
            for ((canonical, matched) in lexiconHits) {
                if (coveredLexicon[canonical]?.id == profile.category.id) {
                    score += 3 + matched.size
                    reasons += "matches $canonical keywords " +
                        matched.sorted().joinToString()
                }
            }
            val memberHits = profile.memberTokens intersect appTokens
            if (memberHits.isNotEmpty()) {
                // Member-profile overlap is weaker evidence and
                // capped so a big category cannot win on noise.
                score += minOf(memberHits.size, 3)
                reasons += "shares tokens with members: " +
                    memberHits.sorted().take(4).joinToString()
            }
            if (score > bestScore) {
                best = profile
                bestScore = score
                bestReasons = reasons
            }
        }
        val component = app.componentString
        if (best != null && bestScore >= 3) {
            return DikcizCategorySuggestion(
                label = app.label,
                component = component,
                packageName = app.packageName,
                categoryId = best.category.id,
                categoryTitle = best.category.title,
                suggestedNewCategory = null,
                score = bestScore,
                confidence = when {
                    bestScore >= 7 -> "high"
                    bestScore >= 4 -> "medium"
                    else -> "low"
                },
                reasons = bestReasons,
            )
        }
        val newCategory = lexiconHits.firstOrNull {
            it.first !in coveredLexicon
        }
        if (newCategory != null) {
            val (canonical, matched) = newCategory
            return DikcizCategorySuggestion(
                label = app.label,
                component = component,
                packageName = app.packageName,
                categoryId = null,
                categoryTitle = null,
                suggestedNewCategory = canonical,
                score = 2 + matched.size,
                confidence = if (matched.size >= 2) "medium" else "low",
                reasons = listOf(
                    "matches $canonical keywords " +
                        matched.sorted().joinToString() +
                        "; no existing category covers it",
                ),
            )
        }
        return DikcizCategorySuggestion(
            label = app.label,
            component = component,
            packageName = app.packageName,
            categoryId = null,
            categoryTitle = null,
            suggestedNewCategory = null,
            score = bestScore,
            confidence = "none",
            reasons = emptyList(),
        )
    }
}
