package org.fossify.home.dikciz

/**
 * The introduction's "Try the search" step: one installed app and a misspelling of its name that the launcher's own
 * matcher really finds first. Pure, so what the screen asks the owner to type is provably findable.
 */
internal object DikcizTrySearch {
    const val MAXIMUM_RESULTS = 4
    private const val MINIMUM_NAME_LENGTH = 5
    private const val MINIMUM_WORD_LENGTH = 4
    private const val CANDIDATE_APPS = 8
    private const val PREFIX_LENGTH = 3

    data class Demo(val app: DikcizLaunchableApp, val typed: String)

    /** What the search shows for [query]: the launcher's own matching and order, with nothing learned yet. */
    fun matches(apps: List<DikcizLaunchableApp>, query: String): List<DikcizLaunchableApp> {
        if (query.isBlank()) return emptyList()
        val found = apps.filter { DikcizFuzzySearch.appMatches(query, it.label, it.packageName) }
        return DikcizFrecencyScoring.rankSearch(found, query, emptyMap()).take(MAXIMUM_RESULTS)
    }

    /** Null only without any app. With no misspelling that works, the start of a name is asked for instead. */
    fun pick(apps: List<DikcizLaunchableApp>): Demo? {
        val byName = apps.sortedBy { it.label.lowercase() }
        val named = byName.filter { app ->
            app.label.length >= MINIMUM_NAME_LENGTH && app.label.all { it.isLetter() || it == ' ' }
        }
        for (app in named.take(CANDIDATE_APPS)) {
            val typed = misspellings(app.label).firstOrNull { matches(apps, it).firstOrNull() == app }
            if (typed != null) return Demo(app, typed)
        }
        val first = byName.firstOrNull() ?: return null
        return Demo(first, first.label.take(PREFIX_LENGTH).lowercase())
    }

    /** Slips a thumb makes in the first word: two neighbouring letters swapped, then one left out. Never the first. */
    fun misspellings(label: String): Sequence<String> {
        val word = label.substringBefore(' ').lowercase()
        if (word.length < MINIMUM_WORD_LENGTH) return emptySequence()
        val swapped = (1 until word.length - 1).asSequence()
            .filter { word[it] != word[it + 1] }
            .map { word.substring(0, it) + word[it + 1] + word[it] + word.substring(it + 2) }
        val dropped = (1 until word.length).asSequence().map { word.removeRange(it, it + 1) }
        return swapped + dropped
    }
}
