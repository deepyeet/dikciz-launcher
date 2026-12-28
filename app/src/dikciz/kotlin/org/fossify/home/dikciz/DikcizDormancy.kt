package org.fossify.home.dikciz

import android.content.Context

/**
 * Dormant-grant suspension (R4), one implementation for
 * every family: lifecycle, the privileged gates and the
 * bridges (D29-1, V-9). Enabling a gate bumps its epoch;
 * a scoped token created before the epoch is suspended
 * for that feature until the owner reaffirms it on the
 * phone. A token minted after the epoch by a pre-epoch
 * parent is the same dormant holder by lineage: checking
 * only the caller's own creation time would let a
 * suspended holder launder its grant through a freshly
 * minted child. Suspension lifts when the owner
 * reaffirms the token itself or every pre-epoch ancestor
 * in its chain. Unknown ancestor creation (0, e.g. a
 * revoked parent) and unreadable lineage fail closed.
 * Owner members never suspend.
 */
internal object DikcizDormancy {

    /** 2020-01-01T00:00:00Z in epoch milliseconds. */
    const val DOCK_EPOCH_CEILING = 1_577_836_800_000L

    /**
     * Test seam: ancestry by token id, null for unreadable
     * lineage. Production never sets it; the real store is
     * read through [ancestorsOf] with a context.
     */
    @Volatile
    var ancestryForTest: ((String) -> List<Pair<String, Long>>?)? =
        null

    /** One holder as enumeration sees it, with its chain. */
    data class HolderRef(
        val id: String,
        val createdAt: Long,
        val ancestors: List<Pair<String, Long>> = emptyList(),
    )

    /**
     * Pure. Moved from
     * `DikcizLifecycle.tokenDormantSuspended`, same
     * semantics: [reaffirmed] holds `token:<id>` entries.
     */
    fun tokenSuspended(
        tokenId: String,
        createdAt: Long,
        ancestors: List<Pair<String, Long>>,
        epoch: Long,
        reaffirmed: Set<String>,
    ): Boolean {
        if (epoch == 0L) return false
        if ("token:$tokenId" in reaffirmed) return false
        return (listOf(tokenId to createdAt) + ancestors).any {
            (id, created) ->
            created < epoch && "token:$id" !in reaffirmed
        }
    }

    /**
     * Ancestor chain for [tokenId], nearest first. Null
     * means the lineage store cannot be read; callers
     * must treat it as suspended. A null [context] is the
     * explicit unit-test seam (production entry points
     * attach a context before any gate): only the member
     * itself is known, so the chain reads empty.
     */
    fun ancestorsOf(
        context: Context?,
        tokenId: String,
    ): List<Pair<String, Long>>? {
        ancestryForTest?.let { return it(tokenId) }
        if (context == null) return emptyList()
        return DikcizRemoteAccessAuth.tokenAncestry(
            context, tokenId,
        )?.map { it.id to it.createdAt }
    }

    /**
     * True for `0 < epoch < 2020-01-01` in milliseconds:
     * written by a dock tile before 0.118, which stored
     * `epoch + 1` instead of the time (V-19), so no
     * existing token was ever suspended by it.
     */
    fun isDockEpoch(epoch: Long): Boolean =
        epoch in 1 until DOCK_EPOCH_CEILING

    /**
     * The epoch a gate actually suspends against. An
     * enabled accessibility/notification gate carrying a
     * dock epoch suspends every non-reaffirmed scoped
     * holder until [DikcizPrivileged.repairDockEpochs]
     * rewrites it, because the stored value proves
     * nothing about when the gate was really turned on.
     */
    fun effectiveEpoch(
        feature: String,
        enabled: Boolean,
        epoch: Long,
    ): Long = if (
        enabled && isDockEpoch(epoch) && feature in DOCK_FEATURES
    ) {
        Long.MAX_VALUE
    } else {
        epoch
    }

    private val DOCK_FEATURES = setOf(
        DikcizPrivileged.FEATURE_ACCESSIBILITY,
        DikcizPrivileged.FEATURE_NOTIFICATION,
    )

    /**
     * Suspended holder ids (`token:<id>`, sorted) for
     * owner review. Post-epoch descendants of a pre-epoch
     * holder are included so the owner can reaffirm or
     * revoke them.
     */
    fun suspendedHolderIds(
        holders: List<HolderRef>,
        epoch: Long,
        reaffirmed: Set<String>,
    ): List<String> = holders
        .filter { holder ->
            tokenSuspended(
                holder.id, holder.createdAt, holder.ancestors,
                epoch, reaffirmed,
            )
        }
        .map { "token:" + it.id }
        .sorted()

    /**
     * Whether one lineage [member] suspends against
     * [epoch], fetching ancestry through [context] only
     * when the member's own creation time cannot decide
     * it. Returns true also when lineage is unreadable:
     * callers throw their family's suspended error either
     * way, so the two cases share one outcome.
     */
    fun memberSuspended(
        member: DikcizActor,
        epoch: Long,
        reaffirmed: Set<String>,
        context: Context?,
    ): Boolean {
        if (member.isOwner) return false
        if (member.kind != DikcizActorKind.ScopedToken) {
            return false
        }
        val tokenId = member.access?.id ?: member.id
        if ("token:$tokenId" in reaffirmed) return false
        val createdAt = member.access?.createdAt ?: 0
        if (epoch == 0L) return false
        // Pre-epoch and not reaffirmed: suspended whatever
        // the chain says, so no store read is needed.
        if (createdAt < epoch) return true
        val ancestors = ancestorsOf(context, tokenId)
            ?: return true
        return tokenSuspended(
            tokenId, createdAt, ancestors, epoch, reaffirmed,
        )
    }
}
