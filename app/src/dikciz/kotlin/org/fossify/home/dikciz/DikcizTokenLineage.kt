package org.fossify.home.dikciz

import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import org.json.JSONArray
import org.json.JSONObject

/**
 * Token lineage and attenuation (design R3).
 *
 * Lineage lives in private `filesDir/control/token-lineage.json`, never in
 * `remote-auth.json` (strict v1/v2 exact-key parsing there would fail
 * closed on an added field) and never in backup/sync payloads. At the
 * first T1a run every pre-existing token is stamped owner-created at the
 * upgrade epoch; after that, a token-admin holder with no lineage row
 * (created while downgraded, or planted) fails closed for administering
 * others while its ordinary grants keep working.
 */
internal data class DikcizTokenLineageRow(
    val tokenId: String,
    /** Null means owner-created (phone UI or owner credential). */
    val parentId: String?,
    val committed: Boolean,
    val createdAt: Long,
)

internal class DikcizTokenLineageStore(private val file: File) {
    data class State(val epoch: Long, val rows: List<DikcizTokenLineageRow>)

    /** Null when no lineage file exists yet (pre-T1a state). */
    fun read(): State? {
        if (!file.exists() && !File(file.path + ".bak").exists()) return null
        val document = JSONObject(AtomicFile(file).openRead().use { input ->
            input.readBytes().toString(StandardCharsets.UTF_8)
        })
        require(document.keys().asSequence().toSet() == setOf(KEY_VERSION, KEY_EPOCH, KEY_ROWS))
        require(document.opt(KEY_VERSION) == VERSION)
        val epoch = (document.opt(KEY_EPOCH) as? Number)?.toLong() ?: error("Invalid lineage epoch")
        val rowsJson = document.getJSONArray(KEY_ROWS)
        require(rowsJson.length() <= MAXIMUM_ROWS)
        val rows = (0 until rowsJson.length()).map { index ->
            val row = rowsJson.getJSONObject(index)
            require(row.keys().asSequence().toSet() == setOf(KEY_TOKEN_ID, KEY_PARENT_ID, KEY_STATE, KEY_CREATED_AT))
            DikcizTokenLineageRow(
                tokenId = row.getString(KEY_TOKEN_ID),
                parentId = if (row.isNull(KEY_PARENT_ID)) null else row.getString(KEY_PARENT_ID),
                committed = when (row.getString(KEY_STATE)) {
                    STATE_COMMITTED -> true
                    STATE_PREPARED -> false
                    else -> error("Invalid lineage state")
                },
                createdAt = row.getLong(KEY_CREATED_AT),
            )
        }
        require(rows.map(DikcizTokenLineageRow::tokenId).distinct().size == rows.size)
        return State(epoch, rows)
    }

    fun write(state: State) {
        val parent = file.parentFile ?: error("Lineage directory unavailable")
        if (!parent.exists() && !parent.mkdirs()) error("Lineage directory unavailable")
        val document = JSONObject()
            .put(KEY_VERSION, VERSION)
            .put(KEY_EPOCH, state.epoch)
            .put(KEY_ROWS, JSONArray(state.rows.map { row ->
                JSONObject()
                    .put(KEY_TOKEN_ID, row.tokenId)
                    .put(KEY_PARENT_ID, row.parentId ?: JSONObject.NULL)
                    .put(KEY_STATE, if (row.committed) STATE_COMMITTED else STATE_PREPARED)
                    .put(KEY_CREATED_AT, row.createdAt)
            }))
        val atomicFile = AtomicFile(file)
        var output: FileOutputStream? = null
        try {
            output = atomicFile.startWrite()
            output.write(document.toString(2).toByteArray(StandardCharsets.UTF_8))
            output.fd.sync()
            atomicFile.finishWrite(output)
        } catch (exception: Exception) {
            output?.let(atomicFile::failWrite)
            throw exception
        }
    }

    private companion object {
        const val VERSION = 1
        const val KEY_VERSION = "version"
        const val KEY_EPOCH = "epoch"
        const val KEY_ROWS = "rows"
        const val KEY_TOKEN_ID = "tokenId"
        const val KEY_PARENT_ID = "parentId"
        const val KEY_STATE = "state"
        const val KEY_CREATED_AT = "createdAt"
        const val STATE_PREPARED = "prepared"
        const val STATE_COMMITTED = "committed"
        const val MAXIMUM_ROWS = 4096
    }
}

/** Pure attenuation and cascade rules; unit-tested without Android state. */
internal object DikcizTokenAttenuation {
    /**
     * Rules attenuation, checked on create and every update regardless of
     * whether either side holds an SMS grant. The smsAddresses rule is the
     * empty-inversion fix: empty means unrestricted, so a restricted
     * parent's child must carry a non-empty subset, while an unrestricted
     * parent's child may be empty (unrestricted) or any subset.
     */
    fun rulesAttenuated(parent: DikcizTokenRules, child: DikcizTokenRules): Boolean {
        if (parent.expiresAt != 0L && (child.expiresAt == 0L || child.expiresAt > parent.expiresAt)) return false
        if (parent.requestsPerMinute != 0 &&
            (child.requestsPerMinute == 0 || child.requestsPerMinute > parent.requestsPerMinute)
        ) return false
        if (parent.smsAddresses.isNotEmpty() &&
            (child.smsAddresses.isEmpty() || !parent.smsAddresses.containsAll(child.smsAddresses))
        ) return false
        return true
    }

    /**
     * Semantic attenuation by probing permits() over the finite registry
     * cell corpus. Grant bundles are never expanded to tool+selector
     * pairs: the special cases in permitsSingle/filterSchema/filterResult
     * (restart safeMode, content resources, call/app/file action subsets,
     * accessibility clipboard, search collections) make bundle expansion
     * unsound, so the probe asks the real predicate about every cell.
     * Permits alone is not equivalence: catalogue visibility and the
     * result/schema filter facets of every permitted cell must also be
     * subsets of the parent's (B3).
     */
    fun grantsAttenuated(
        parentPermissions: Set<String>,
        parentRules: DikcizTokenRules,
        childPermissions: Set<String>,
        childRules: DikcizTokenRules,
    ): Boolean {
        if (DikcizRemotePolicy.OWNER in childPermissions && DikcizRemotePolicy.OWNER !in parentPermissions) {
            return false
        }
        if (!rulesAttenuated(parentRules, childRules)) return false
        val parent = DikcizRemoteAccess("attenuation-parent", "parent", parentPermissions, parentRules) { true }
        val child = DikcizRemoteAccess("attenuation-child", "child", childPermissions, childRules) { true }
        // Catalogue visibility (null request) is itself a capability:
        // a child must not see a tool the parent cannot see.
        for (type in DikcizCommandRegistry.CELLS.map { it.type }.distinct()) {
            if (type in DikcizCommandRegistry.LOCAL_TYPES) continue
            if (DikcizRemotePolicy.permits(child, type, null) &&
                !DikcizRemotePolicy.permits(parent, type, null)
            ) return false
        }
        for (cell in DikcizCommandRegistry.CELLS) {
            if (cell.type in DikcizCommandRegistry.LOCAL_TYPES) continue
            var childPermitsCell = false
            for (request in probeRequests(cell, childRules)) {
                val childPermits = DikcizRemotePolicy.permits(child, cell.type, request) &&
                    childRules.permits(cell.type, request)
                if (!childPermits) continue
                childPermitsCell = true
                val parentPermits = DikcizRemotePolicy.permits(parent, cell.type, request) &&
                    parentRules.permits(cell.type, request)
                if (!parentPermits) return false
            }
            if (!childPermitsCell) continue
            // Result/schema filter subsetting (B3): permits() equality is
            // not semantic equivalence. filterResult/filterCatalogue may
            // expose more to the child than the parent on the same cell
            // (simList phone numbers are the canonical case), so the
            // child's filter facets must be a subset of the parent's.
            val childFacets = DikcizRemotePolicy.capabilityFacets(child, cell)
            if (childFacets.isNotEmpty() &&
                !DikcizRemotePolicy.capabilityFacets(parent, cell).containsAll(childFacets)
            ) return false
        }
        return true
    }

    private fun probeRequests(cell: DikcizCommandCell, childRules: DikcizTokenRules): List<JSONObject> {
        val base = JSONObject()
        for ((field, value) in cell.predicate) {
            when {
                value == DikcizCommandRegistry.ABSENT -> Unit
                value == DikcizCommandRegistry.OWNER_COLLECTION -> base.put(field, "owner-collection-probe")
                value == DikcizCommandRegistry.RESERVED_COLLECTION -> base.put(field, "docs")
                value == "true" -> base.put(field, true)
                value == "false" -> base.put(field, false)
                else -> base.put(field, value)
            }
        }
        if (cell.type == "contentBatch") {
            val operation = JSONObject()
                .put("resource", cell.predicate["resource"] ?: "contacts")
                .put("operation", cell.predicate["operation"] ?: "create")
            return listOf(JSONObject().put("operations", JSONArray().put(operation)))
        }
        val requests = mutableListOf(base)
        // SMS address rules: probe each child address plus one outside any
        // allowlist, for both the read filter and the send recipient.
        if (cell.type == "contentQuery" && cell.predicate["resource"] == "sms") {
            for (address in childRules.smsAddresses + OUTSIDE_ADDRESS) {
                requests += JSONObject(base.toString()).put("filter", JSONObject().put("address", address))
            }
        }
        if (cell.type == "smsSend") {
            for (address in childRules.smsAddresses + OUTSIDE_ADDRESS) {
                requests += JSONObject(base.toString()).put("recipient", address)
            }
        }
        return requests
    }

    private const val OUTSIDE_ADDRESS = "+10000000000-probe"

    /** Ancestor chain for [tokenId], nearest first; empty for owner-created or missing rows. */
    fun ancestors(rows: List<DikcizTokenLineageRow>, tokenId: String): List<String> {
        val byId = rows.associateBy(DikcizTokenLineageRow::tokenId)
        val chain = mutableListOf<String>()
        var current = byId[tokenId]?.parentId
        while (current != null && current !in chain && chain.size <= rows.size) {
            chain += current
            current = byId[current]?.parentId
        }
        return chain
    }

    fun descendants(rows: List<DikcizTokenLineageRow>, tokenId: String): Set<String> {
        val children = rows.filter { it.parentId != null }.groupBy { it.parentId!! }
        val found = mutableSetOf<String>()
        val queue = ArrayDeque(listOf(tokenId))
        while (queue.isNotEmpty()) {
            val next = queue.removeFirst()
            for (child in children[next].orEmpty()) {
                if (found.add(child.tokenId)) queue.addLast(child.tokenId)
            }
        }
        return found
    }

    data class EffectiveState(val enabled: Boolean, val reason: String?)

    /**
     * Stored enabled is not effective-enabled. Disabling a parent
     * effectively disables its subtree (re-enable restores descendants
     * that were not individually disabled); narrowing a parent below a
     * descendant effectively disables that descendant; revoking a parent
     * effectively disables descendants until the owner adopts or revokes
     * them. Rotation changes nothing.
     */
    fun effectiveState(
        tokenId: String,
        storedEnabled: Map<String, Boolean>,
        rows: List<DikcizTokenLineageRow>,
        linkAttenuated: (childId: String, parentId: String) -> Boolean,
    ): EffectiveState {
        if (storedEnabled[tokenId] != true) return EffectiveState(false, REASON_DISABLED)
        val byId = rows.associateBy(DikcizTokenLineageRow::tokenId)
        var childId = tokenId
        var parentId = byId[tokenId]?.parentId
        val seen = mutableSetOf(tokenId)
        while (parentId != null) {
            if (!seen.add(parentId)) return EffectiveState(false, REASON_LINEAGE_CYCLE)
            val parentEnabled = storedEnabled[parentId]
                ?: return EffectiveState(false, REASON_PARENT_REVOKED)
            if (!linkAttenuated(childId, parentId)) return EffectiveState(false, REASON_EXCEEDS_PARENT)
            if (!parentEnabled) return EffectiveState(false, REASON_PARENT_DISABLED)
            childId = parentId
            parentId = byId[parentId]?.parentId
        }
        return EffectiveState(true, null)
    }

    /** Nearest finite ancestor rate caps the whole subtree in aggregate. */
    fun aggregateRate(
        tokenId: String,
        rows: List<DikcizTokenLineageRow>,
        rates: Map<String, Int>,
    ): Int = aggregateBucket(tokenId, rows, rates).first

    /**
     * Aggregate bucket (B2): the shared set is the whole subtree of the
     * nearest finite-rate ancestor, ancestor included, so siblings share
     * one cap and minting children cannot multiply throughput. Counting
     * only the caller's own subtree would let each sibling spend the
     * full ancestor rate independently.
     */
    fun aggregateBucket(
        tokenId: String,
        rows: List<DikcizTokenLineageRow>,
        rates: Map<String, Int>,
    ): Pair<Int, Set<String>> {
        for (ancestor in ancestors(rows, tokenId)) {
            val rate = rates[ancestor] ?: continue
            if (rate > 0) return rate to (descendants(rows, ancestor) + ancestor)
        }
        return 0 to emptySet()
    }

    const val REASON_DISABLED = "disabled"
    const val REASON_PARENT_DISABLED = "parent_disabled"
    const val REASON_PARENT_REVOKED = "parent_revoked"
    const val REASON_EXCEEDS_PARENT = "exceeds_parent"
    const val REASON_LINEAGE_CYCLE = "lineage_cycle"
}
