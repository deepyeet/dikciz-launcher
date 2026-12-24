package org.fossify.home.dikciz

/**
 * Settings search (P3a-T3): its own scoring profile over the
 * static registry. Stores nothing, logs nothing, never reaches
 * app search, the graph, query memory, or MCP. Typo tolerance
 * reuses the app-search core ([DikcizTextMatcher]) unchanged:
 * edits only from 4 letters, 1 edit (2 from 8 letters).
 */
internal data class IndexedSettingsRow(
    val rowId: String,
    val screen: SettingsScreenId,
    val title: String,
    val section: String?,
    val screenTitle: String,
    val keywords: String,
    val guarded: Boolean,
    val available: Boolean = true,
    val unavailableReason: String? = null,
)

internal data class SettingsHit(
    val rowId: String,
    val screen: SettingsScreenId,
    val score: Int,
)

internal object SettingsSearch {
    private const val TITLE_WEIGHT = 3
    private const val KEYWORD_WEIGHT = 2
    private const val SECTION_WEIGHT = 1

    fun search(
        query: String,
        rows: List<IndexedSettingsRow>,
        limit: Int = 20,
    ): List<SettingsHit> {
        val terms = DikcizTextMatcher.fold(query.trim().lowercase())
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
        if (terms.isEmpty() || limit <= 0) return emptyList()
        return rows.mapIndexedNotNull { index, row ->
            val score = score(terms, row) ?: return@mapIndexedNotNull null
            listOf(
                score, row.title.length, index,
            ) to SettingsHit(row.rowId, row.screen, score)
        }
            .sortedWith(
                compareByDescending<Pair<List<Int>, SettingsHit>> {
                    it.first[0]
                }.thenBy { it.first[1] }.thenBy { it.first[2] },
            )
            .take(limit)
            .map { it.second }
    }

    private fun score(
        terms: List<String>,
        row: IndexedSettingsRow,
    ): Int? {
        var total = 0
        for (term in terms) {
            val best = listOf(
                TITLE_WEIGHT * quality(term, row.title),
                KEYWORD_WEIGHT * quality(term, row.keywords),
                SECTION_WEIGHT * quality(
                    term,
                    listOfNotNull(row.section, row.screenTitle)
                        .joinToString(" "),
                ),
            ).max()
            if (best == 0) return null
            total += best
        }
        return total
    }

    /**
     * Match quality: exact title, beginning of title, beginning
     * of a word, substring, then typo. One/two-letter terms only
     * match beginnings of words.
     */
    private fun quality(term: String, field: String): Int {
        if (field.isEmpty()) return 0
        val folded = DikcizTextMatcher.fold(field.lowercase())
        val words = folded.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotEmpty() }
        return when {
            folded == term -> 40
            folded.startsWith(term) -> 30
            words.any { it.startsWith(term) } -> 20
            term.length <= 2 -> 0
            folded.contains(term) -> 15
            DikcizTextMatcher.typoMatches(term, folded) -> 10
            else -> 0
        }
    }
}
