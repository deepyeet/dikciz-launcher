package org.fossify.home.dikciz.drawer

import java.util.Locale

/**
 * PL-4.4 display-only matched-letter computation for visible search rows.
 * Never participates in search scoring or ranking (P-2).
 *
 * Strategy per query term:
 * 1. Exact case-insensitive substring match in [label].
 * 2. Word-boundary / camelCase initialism match (e.g. "agv" -> AdGuard VPN).
 * 3. Greedy case-insensitive subsequence match, preferring word starts.
 */
internal object DrawerMatchHighlight {
    private val WHITESPACE = Regex("\\s+")

    fun matchedIndices(label: String, queryText: String): Set<Int> {
        val trimmed = queryText.trim()
        if (label.isEmpty() || trimmed.isEmpty()) return emptySet()
        val lowerLabel = label.lowercase(Locale.ROOT)
        val terms = trimmed.lowercase(Locale.ROOT)
            .split(WHITESPACE)
            .filter { it.isNotEmpty() }
        if (terms.isEmpty()) return emptySet()
        val result = linkedSetOf<Int>()
        for (term in terms) {
            val hit = substringIndices(lowerLabel, term)
                ?: initialismIndices(label, lowerLabel, term)
                ?: subsequenceIndices(label, lowerLabel, term)
            if (hit != null) {
                result.addAll(hit)
            }
        }
        return result
    }

    private fun substringIndices(
        lowerLabel: String,
        term: String,
    ): List<Int>? {
        val start = lowerLabel.indexOf(term)
        if (start < 0) return null
        return List(term.length) { offset -> start + offset }
    }

    private fun initialismIndices(
        label: String,
        lowerLabel: String,
        term: String,
    ): List<Int>? {
        val boundaries = boundaryPositions(label)
        if (boundaries.size < term.length) return null
        val matched = mutableListOf<Int>()
        var boundaryCursor = 0
        for (ch in term) {
            var found = -1
            while (boundaryCursor < boundaries.size) {
                val pos = boundaries[boundaryCursor]
                boundaryCursor++
                if (lowerLabel[pos] == ch) {
                    found = pos
                    break
                }
            }
            if (found < 0) return null
            matched += found
        }
        return matched
    }

    private fun subsequenceIndices(
        label: String,
        lowerLabel: String,
        term: String,
    ): List<Int>? {
        val boundaries = boundaryPositions(label).toSet()
        val matched = mutableListOf<Int>()
        var cursor = 0
        for (index in term.indices) {
            val ch = term[index]
            val remaining = term.length - index - 1
            var found = -1
            var boundaryHit = -1
            var pos = cursor
            while (pos < lowerLabel.length) {
                if (lowerLabel[pos] == ch) {
                    if (found < 0) found = pos
                    if (pos in boundaries &&
                        canFinishFrom(lowerLabel, term, index + 1, pos + 1)
                    ) {
                        boundaryHit = pos
                        break
                    }
                }
                pos++
            }
            val chosen = if (boundaryHit >= 0) boundaryHit else found
            if (chosen < 0) return null
            if (chosen + remaining >= lowerLabel.length && remaining > 0) {
                return null
            }
            matched += chosen
            cursor = chosen + 1
        }
        return matched
    }

    private fun canFinishFrom(
        lowerLabel: String,
        term: String,
        termIndex: Int,
        labelStart: Int,
    ): Boolean {
        var cursor = labelStart
        for (i in termIndex until term.length) {
            val next = lowerLabel.indexOf(term[i], cursor)
            if (next < 0) return false
            cursor = next + 1
        }
        return true
    }

    private fun boundaryPositions(label: String): List<Int> {
        val positions = mutableListOf<Int>()
        for (i in label.indices) {
            val c = label[i]
            if (i == 0) {
                if (c.isLetterOrDigit()) positions += i
            } else {
                val prev = label[i - 1]
                val afterSeparator = !prev.isLetterOrDigit() && c.isLetterOrDigit()
                val camelHump = prev.isLowerCase() && c.isUpperCase()
                if (afterSeparator || camelHump) {
                    positions += i
                }
            }
        }
        return positions
    }
}
