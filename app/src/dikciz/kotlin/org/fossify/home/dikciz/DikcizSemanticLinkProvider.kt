package org.fossify.home.dikciz

/**
 * Semantic-link slot for the app graph (AG1, FRECENT §4.3).
 *
 * v1.0 ships [NONE] only: no distilled pack, no asset, zero
 * runtime cost, affinity always `0.0`. A future provider
 * (v1.1, OD-M13) returns relatedness in `[0.0, 1.0]` and
 * [DikcizAppGraphEngine] blends it inside the same `[0, 1]`
 * graph affinity (`0.85 * phase1 + 0.15 * semantic`), so the
 * search-prior cap `min(12, ...) < 14` and every surface
 * weight stay untouched when it lands.
 *
 * Keys are serialized [AppTargetKey] strings (bare `pkg/cls`
 * personal, `pkg/cls#u<serial>` work profile). Pure Kotlin:
 * no Android types, no I/O, no permissions.
 */
internal interface DikcizSemanticLinkProvider {
    /**
     * Semantic relatedness of [candidateKey] to the live
     * [contextKeys] (anchor first, then background), in
     * `[0.0, 1.0]`. Implementations must be deterministic and
     * must return `0.0` for unknown or malformed keys rather
     * than throwing; the engine additionally coerces the
     * result into range and treats a throwing provider as
     * `0.0` (fail-closed: a broken pack never lifts an app).
     */
    fun semanticAffinity(
        contextKeys: List<String>,
        candidateKey: String,
    ): Double

    companion object {
        /** The v1.0 provider: always `0.0`, no state. */
        val NONE: DikcizSemanticLinkProvider =
            object : DikcizSemanticLinkProvider {
                override fun semanticAffinity(
                    contextKeys: List<String>,
                    candidateKey: String,
                ): Double = 0.0
            }
    }
}

/**
 * A semantic provider whose value is a prior, blended
 * by the engine with the D29-16 formula instead of the
 * 0.85/0.15 semantic blend: the prior may only lift the
 * learned affinity, never lower it, and its share fades
 * as the anchor's outgoing evidence grows. Shadow-only
 * until the owner turns it on.
 */
internal interface DikcizPriorBlendProvider :
    DikcizSemanticLinkProvider {
    fun blendedAffinity(
        contextKeys: List<String>,
        candidateKey: String,
        learned: Double,
        outgoingEvidence: Double,
    ): Double
}
