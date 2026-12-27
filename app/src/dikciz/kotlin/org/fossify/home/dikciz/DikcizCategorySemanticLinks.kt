package org.fossify.home.dikciz

/**
 * Category semantic links (0.116.0, NS-5): soft
 * co-category affinity for the app graph, shadow-only.
 * Two apps sharing a non-generic category title are
 * fully related ([AFFINITY] 1.0); everything else gets
 * 0.0. The engine blends semantic relatedness at a
 * 0.15 share (SEMANTIC_SHARE), so the contribution to
 * graph affinity is capped at 0.15 there; returning
 * 0.15 here would double-cap it to 0.0225 and make
 * the shadow candidate measure the cap, not the
 * categories. `System` and
 * `Ungrouped` never link (nearly every phone has a big
 * System bucket; linking through it would lift noise).
 *
 * The live graph keeps [DikcizSemanticLinkProvider.NONE]
 * in 0.116.0; this provider is constructed only for the
 * paired shadow candidate in `frecency_frecency_explain`,
 * so no live ranking changes. That arm is excluded from
 * the default-flip gate (NS-5 review B2), labelled
 * `flipGateEligible: false` in its output: the links are
 * built from the owner's current category labels and
 * applied retrospectively to historical trials, so label
 * information from after a trial leaks into it. It is an
 * exploratory upper bound, never flip evidence; enabling
 * semantic links live needs a leak-free evaluation (for
 * example labels frozen before the trial window).
 *
 * Keys are serialized target keys (`pkg/cls`, work copies
 * `pkg/cls#u<serial>`); matching is by package, because
 * the shadow event log is package-level and a category
 * membership names one copy of an app whose other copy
 * is the same app for affinity purposes. Unknown or
 * malformed keys return `0.0`, never throw.
 */
internal class DikcizCategorySemanticLinks(
    categoriesByPackage: Map<String, Set<String>>,
) : DikcizSemanticLinkProvider {
    // Normalized once: generic titles dropped, titles
    // trimmed/lowercased so " Travel " links with "travel".
    private val titlesByPackage: Map<String, Set<String>> =
        categoriesByPackage.mapValues { (_, titles) ->
            titles.mapNotNull { normalize(it) }.toSet()
        }.filterValues { it.isNotEmpty() }

    override fun semanticAffinity(
        contextKeys: List<String>,
        candidateKey: String,
    ): Double {
        val candidatePackage = packageOf(candidateKey)
        val candidate = titlesByPackage[candidatePackage]
            ?: return 0.0
        if (candidate.isEmpty()) return 0.0
        for (contextKey in contextKeys) {
            // Same app, other profile copy: no self-link.
            if (packageOf(contextKey) == candidatePackage) continue
            val context = titlesByPackage[packageOf(contextKey)]
                ?: continue
            if (context.any { it in candidate }) return AFFINITY
        }
        return 0.0
    }

    companion object {
        /** Relatedness of a shared non-generic category. */
        const val AFFINITY = 1.0

        /** Engine semantic share: contribution cap. */
        const val MAX_CONTRIBUTION = 0.15

        private val GENERIC_TITLES = setOf("system", "ungrouped")

        private fun normalize(title: String): String? =
            title.trim().lowercase()
                .takeIf { it.isNotEmpty() && it !in GENERIC_TITLES }

        private fun packageOf(key: String): String =
            key.substringBefore('/').substringBefore('#')

        /**
         * Provider over the owner's effective categories.
         * [blockedPackages] (hidden/dont-learn) are stripped
         * so a private app cannot lift a visible one through
         * a shared category.
         */
        fun fromCategories(
            categories: List<DikcizAppCategory>,
            blockedPackages: Set<String> = emptySet(),
        ): DikcizCategorySemanticLinks {
            val byPackage = mutableMapOf<String, MutableSet<String>>()
            for (category in categories) {
                if (normalize(category.title) == null) continue
                for (packageName in category.packages) {
                    if (packageName in blockedPackages) continue
                    byPackage.getOrPut(packageName) { mutableSetOf() }
                        .add(category.title)
                }
            }
            return DikcizCategorySemanticLinks(byPackage)
        }
    }
}
