package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * Hand-written domain transition prior (D29-16), shadow
 * measurement only. This is not learned behaviour and
 * not evidence: values come from the bundled
 * `assets/graph/domain-prior-v1.json` table
 * (`"basis": "hand-written"`, gated by
 * scripts/check-graph-prior.py), domains come only from
 * the audited popular-app table and explicit manifest
 * roles (never model guesses), and the result is never
 * saved, never shown as a label or category, and never
 * reaches live ranking. Turning it on is an owner
 * decision after real-phone shadow numbers (default
 * no); until then only the shadow evaluation reads it.
 *
 * Blend (plan 4.9): with n = decayed outgoing evidence
 * of the anchor,
 * `share(n) = 0.5 * 3 / (3 + n)` and
 * `affinity = learned + (1 - learned) * share(n) * prior`.
 * It never lowers the learned score, fades as evidence
 * grows, and equals the learned score when there is no
 * prior entry. A broken or absent asset fails closed to
 * no prior.
 */
internal class DikcizDomainPriorProvider(
    private val prior: Map<DikcizAppDomain, Map<DikcizAppDomain, Double>>,
    private val domainOfPackage: (String) -> DikcizAppDomain?,
) : DikcizPriorBlendProvider {

    override fun semanticAffinity(
        contextKeys: List<String>,
        candidateKey: String,
    ): Double {
        val anchor = contextKeys.firstOrNull() ?: return 0.0
        val anchorDomain = domainOfPackage(packageOf(anchor))
            ?: return 0.0
        val candidateDomain =
            domainOfPackage(packageOf(candidateKey)) ?: return 0.0
        return prior[anchorDomain]?.get(candidateDomain)
            ?.coerceIn(0.0, 1.0) ?: 0.0
    }

    override fun blendedAffinity(
        contextKeys: List<String>,
        candidateKey: String,
        learned: Double,
        outgoingEvidence: Double,
    ): Double = blend(
        learned = learned,
        prior = semanticAffinity(contextKeys, candidateKey),
        outgoingEvidence = outgoingEvidence,
    )

    companion object {
        const val ASSET_PATH = "graph/domain-prior-v1.json"

        /** Prior share at evidence [n]: 0.5 cold, fading. */
        fun share(outgoingEvidence: Double): Double {
            val n = if (outgoingEvidence.isFinite()) {
                outgoingEvidence.coerceAtLeast(0.0)
            } else {
                0.0
            }
            return 0.5 * 3.0 / (3.0 + n)
        }

        fun blend(
            learned: Double,
            prior: Double,
            outgoingEvidence: Double,
        ): Double {
            val safeLearned = learned.coerceIn(0.0, 1.0)
            val safePrior = if (prior.isFinite()) {
                prior.coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            return (safeLearned + (1.0 - safeLearned) *
                share(outgoingEvidence) * safePrior)
                .coerceIn(safeLearned, 1.0)
        }

        private fun packageOf(key: String): String =
            key.substringBefore('/').substringBefore('#')

        /**
         * Parse the bundled asset text; any defect (bad
         * JSON, wrong basis, unknown domain, out-of-range
         * value, too many targets) yields an empty prior,
         * so ranking is byte-identical to no asset.
         */
        fun parse(
            text: String?,
            domainOfPackage: (String) -> DikcizAppDomain?,
        ): DikcizDomainPriorProvider {
            val empty = DikcizDomainPriorProvider(
                emptyMap(), domainOfPackage)
            if (text.isNullOrBlank()) return empty
            return runCatching {
                val root = JSONObject(text)
                require(root.optInt("version", -1) == 1)
                require(root.optString("basis") == "hand-written")
                val priorJson = root.getJSONObject("prior")
                val prior = mutableMapOf<
                    DikcizAppDomain,
                    Map<DikcizAppDomain, Double>>()
                for (sourceName in priorJson.keys()) {
                    val source = DikcizAppDomain
                        .fromPersistedValue(sourceName)
                        ?: error("unknown source $sourceName")
                    val targetsJson =
                        priorJson.getJSONObject(sourceName)
                    require(targetsJson.length() in 1..6)
                    val targets = mutableMapOf<
                        DikcizAppDomain, Double>()
                    for (targetName in targetsJson.keys()) {
                        val target = DikcizAppDomain
                            .fromPersistedValue(targetName)
                            ?: error("unknown target $targetName")
                        require(target != source)
                        val entry =
                            targetsJson.getJSONArray(targetName)
                        require(entry.length() == 2)
                        val value = entry.getInt(0)
                        require(value in 0..100)
                        require(entry.getString(1).isNotBlank())
                        targets[target] = value / 100.0
                    }
                    prior[source] = targets
                }
                DikcizDomainPriorProvider(prior, domainOfPackage)
            }.getOrElse { empty }
        }
    }
}
