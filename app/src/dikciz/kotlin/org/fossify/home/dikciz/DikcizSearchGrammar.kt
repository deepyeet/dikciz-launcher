package org.fossify.home.dikciz

/**
 * Search grammar + scoped prefixes (0.55.0, backlog item 4).
 *
 *   g:  groups        s:  settings     >   actions/shortcuts
 *   c:  contacts      n:  notifications (parsed; provider
 *                         deferred for privacy, reports
 *                         unavailable instead of pretending)
 *   f:  files         ?   grammar help
 *   a:  apps (explicit)
 *
 * Operators anywhere in the query:
 *   -term        exclude strict (0-edit) matches of term, so
 *                -nuse never typo-excludes Muse
 *   "exact"      exact-phrase term (substring, case-insensitive)
 *   in:group     only apps in a group whose title strictly
 *                (0-edit) matches
 *   tag:name     same group filter by tag name
 * Remaining terms AND together through the fuzzy matcher.
 *
 * A scope prefix only counts at the start of the query, so
 * typing a colon inside a name never hijacks the search.
 * Pure and unit-tested; the drawer and the provider query
 * share this parser so both surfaces agree.
 */
internal enum class DikcizSearchScope(val prefix: String, val label: String) {
    Apps("a:", "Apps"),
    Groups("g:", "Groups"),
    Settings("s:", "Settings"),
    Actions(">", "Actions"),
    Contacts("c:", "Contacts"),
    Notifications("n:", "Notifications"),
    Files("f:", "Files"),
    Calendar("e:", "Calendar"),
    Help("?", "Help"),
}

internal data class DikcizParsedQuery(
    val raw: String,
    val scope: DikcizSearchScope? = null,
    /** Remaining search text (terms joined by space). */
    val text: String = "",
    val excludes: List<String> = emptyList(),
    val exactPhrases: List<String> = emptyList(),
    val groupFilter: String? = null,
) {
    val isBlank: Boolean
        get() = text.isBlank() && exactPhrases.isEmpty() &&
            scope == null && groupFilter == null

    // Strict queries hoisted per exclusion/group term, built
    // once per parsed query instead of once per app checked.
    // A PreparedQuery owns reusable DP scratch and is not
    // thread-safe, so a parsed query belongs to one ranking
    // pass; parse again for a concurrent pass. These are body
    // properties, not constructor properties, so data-class
    // equality/copy stay over the parsed fields alone.
    private val excludeQueries:
        List<DikcizFuzzySearch.PreparedQuery> by lazy {
            excludes.map { DikcizFuzzySearch.PreparedQuery(it) }
        }
    private val groupQuery: DikcizFuzzySearch.PreparedQuery? by lazy {
        groupFilter?.let { DikcizFuzzySearch.PreparedQuery(it) }
    }

    /** Packages the owner alias for a query token points at. */
    fun aliasPackages(aliases: Map<String, String>): Set<String> {
        if (aliases.isEmpty()) return emptySet()
        val tokens = text.lowercase().split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        return tokens.mapNotNull { aliases[it] }.toSet()
    }

    /**
     * Strict (0-edit) exclusion against label or package:
     * `-nuse` excludes literal `nuse` matches without
     * typo-excluding `Muse`.
     */
    fun isExcluded(label: String, packageName: String): Boolean =
        excludeQueries.any { prepared ->
            prepared.scoreStrict(label) != null ||
                prepared.scoreStrict(packageName) != null
        }

    fun matchesExact(label: String, packageName: String): Boolean =
        exactPhrases.all { phrase ->
            label.contains(phrase, ignoreCase = true) ||
                packageName.contains(phrase, ignoreCase = true)
        }

    /**
     * Group filter: [groupMembersByPackage] maps package ->
     * group titles. No filter matches everything; a filter
     * matches when any of the package's group titles strictly
     * (0-edit) matches it, so group titles never typo-collide.
     */
    fun matchesGroup(
        packageName: String,
        groupMembersByPackage: Map<String, Set<String>>,
    ): Boolean {
        val prepared = groupQuery ?: return true
        val titles = groupMembersByPackage[packageName].orEmpty()
        return titles.any { title ->
            prepared.scoreStrict(title) != null
        }
    }

    /** Provider kinds this scope allows; null = all kinds. */
    fun allowedKinds(): Set<DikcizSearchProviderKind>? = when (scope) {
        null -> null
        DikcizSearchScope.Apps, DikcizSearchScope.Groups ->
            setOf(DikcizSearchProviderKind.Apps)
        DikcizSearchScope.Settings ->
            setOf(DikcizSearchProviderKind.Settings)
        DikcizSearchScope.Actions ->
            setOf(DikcizSearchProviderKind.Actions)
        DikcizSearchScope.Contacts ->
            setOf(DikcizSearchProviderKind.Contacts)
        DikcizSearchScope.Files ->
            setOf(DikcizSearchProviderKind.Files)
        DikcizSearchScope.Calendar ->
            setOf(DikcizSearchProviderKind.Calendar)
        // Notification search is deferred (highest privacy);
        // the scope parses and yields no kinds, so surfaces
        // report it unavailable rather than silently searching
        // everything.
        DikcizSearchScope.Notifications -> emptySet()
        DikcizSearchScope.Help -> emptySet()
    }
}

internal object DikcizSearchGrammar {
    const val HELP_TEXT =
        "Scopes: a: apps · g: groups · s: settings · > actions " +
            "· c: contacts · f: files · e: calendar · ? help. " +
            "Operators: -exclude, \"exact phrase\", in:group, tag:name."

    fun parse(rawQuery: String): DikcizParsedQuery {
        var rest = rawQuery.trim()
        var scope: DikcizSearchScope? = null
        if (rest.startsWith("?") &&
            (rest.length == 1 || rest[1].isWhitespace())
        ) {
            scope = DikcizSearchScope.Help
            rest = rest.drop(1).trim()
        } else if (rest.startsWith(">")) {
            scope = DikcizSearchScope.Actions
            rest = rest.drop(1).trim()
        } else {
            val prefix = rest.take(2).lowercase()
            val matched = DikcizSearchScope.entries.firstOrNull {
                it.prefix == prefix && it.prefix.length == 2
            }
            if (matched != null) {
                scope = matched
                rest = rest.drop(2).trim()
            }
        }
        val excludes = mutableListOf<String>()
        val exactPhrases = mutableListOf<String>()
        var groupFilter: String? = null
        val terms = mutableListOf<String>()
        var index = 0
        while (index < rest.length) {
            when {
                rest[index].isWhitespace() -> index += 1
                rest[index] == '"' -> {
                    val end = rest.indexOf('"', index + 1)
                    if (end < 0) {
                        // Unterminated quote: treat the rest as
                        // the phrase (typing in progress).
                        exactPhrases += rest.substring(index + 1)
                        index = rest.length
                    } else {
                        exactPhrases += rest.substring(index + 1, end)
                        index = end + 1
                    }
                }
                else -> {
                    var end = index
                    while (end < rest.length && !rest[end].isWhitespace()) {
                        end += 1
                    }
                    val token = rest.substring(index, end)
                    index = end
                    when {
                        token.startsWith("-") && token.length > 1 ->
                            excludes += token.drop(1)
                        token.lowercase().startsWith("in:") &&
                            token.length > 3 ->
                            groupFilter = token.drop(3)
                        token.lowercase().startsWith("tag:") &&
                            token.length > 4 ->
                            groupFilter = token.drop(4)
                        else -> terms += token
                    }
                }
            }
        }
        // Exact phrases also search as text so fuzzy ranking
        // still orders them; matchesExact enforces the phrase.
        val text = (terms + exactPhrases).joinToString(" ").trim()
        return DikcizParsedQuery(
            raw = rawQuery,
            scope = scope,
            text = text,
            excludes = excludes,
            exactPhrases = exactPhrases.filter { it.isNotBlank() },
            groupFilter = groupFilter,
        )
    }
}
