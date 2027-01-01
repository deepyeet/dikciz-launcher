package org.fossify.home.dikciz

import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Agent category proposals (C4, owner decision O3).
 *
 * A limited token holding `launcher.edit.v7` may propose
 * category memberships; it may no longer write categories
 * directly (see [DikcizRemotePolicy]). Proposals change
 * nothing by themselves: they wait in the private store
 * below and appear in the owner's Review suggestions
 * sheet, where only the owner's Apply tap files them
 * (with the usual Undo). Full-owner tokens and tokens
 * with an explicit `command.categoryManage.action.*`
 * grant keep direct writes.
 *
 * Storage: `filesDir/control/category-proposals.json`,
 * registered OUT in private-store-fates-v1.json, so it
 * is excluded from backups and never leaves the phone.
 * At most [MAXIMUM_ROWS] rows, each expiring after
 * [EXPIRY_MILLISECONDS]; a row is also withdrawn when
 * its token expires, is disabled or is revoked (the
 * caller passes the live token ids and stale rows are
 * pruned on every read). The reason is untrusted text:
 * stored plain, collapsed to one line, shown as text,
 * and never returned to another client.
 */
internal data class DikcizCategoryProposal(
    val id: String,
    /** Null for a proposal made on the phone itself. */
    val tokenId: String?,
    val clientName: String,
    /** Existing category id, or null for a proposed new one. */
    val categoryId: String?,
    /** Resolved existing title, or the proposed new title. */
    val categoryTitle: String,
    val component: String,
    val reason: String,
    val createdAt: Long,
    val expiresAt: Long,
) {
    val packageName: String get() = component.substringBefore('/')

    fun toJson(): JSONObject = JSONObject()
        .put(KEY_ID, id)
        .put(KEY_TOKEN_ID, tokenId ?: JSONObject.NULL)
        .put(KEY_CLIENT_NAME, clientName)
        .put(KEY_CATEGORY_ID, categoryId ?: JSONObject.NULL)
        .put(KEY_CATEGORY_TITLE, categoryTitle)
        .put(KEY_COMPONENT, component)
        .put(KEY_REASON, reason)
        .put(KEY_CREATED_AT, createdAt)
        .put(KEY_EXPIRES_AT, expiresAt)

    companion object {
        private const val KEY_ID = "id"
        private const val KEY_TOKEN_ID = "tokenId"
        private const val KEY_CLIENT_NAME = "clientName"
        private const val KEY_CATEGORY_ID = "categoryId"
        private const val KEY_CATEGORY_TITLE = "categoryTitle"
        private const val KEY_COMPONENT = "component"
        private const val KEY_REASON = "reason"
        private const val KEY_CREATED_AT = "createdAt"
        private const val KEY_EXPIRES_AT = "expiresAt"

        /** Null when the stored row is malformed; it is dropped. */
        fun fromJson(document: JSONObject): DikcizCategoryProposal? {
            fun text(key: String, maximum: Int): String? =
                (document.opt(key) as? String)
                    ?.takeIf { it.isNotBlank() && it.length <= maximum }
            fun optionalText(key: String, maximum: Int): String? =
                if (document.isNull(key)) {
                    null
                } else {
                    text(key, maximum)
                }
            val id = text(KEY_ID, 64) ?: return null
            val clientName = text(KEY_CLIENT_NAME, 80) ?: return null
            val title = text(
                KEY_CATEGORY_TITLE,
                DikcizCategoriesConfiguration.MAXIMUM_TITLE_CHARACTERS,
            ) ?: return null
            val component = text(
                KEY_COMPONENT,
                DikcizCategoriesConfiguration.MAXIMUM_COMPONENT_CHARACTERS,
            )?.takeIf { '/' in it } ?: return null
            val createdAt = document.optLong(KEY_CREATED_AT, 0)
            val expiresAt = document.optLong(KEY_EXPIRES_AT, 0)
            if (createdAt <= 0 || expiresAt <= createdAt) return null
            return DikcizCategoryProposal(
                id = id,
                tokenId = optionalText(KEY_TOKEN_ID, 64),
                clientName = clientName,
                categoryId = optionalText(
                    KEY_CATEGORY_ID,
                    DikcizCategoriesConfiguration.MAXIMUM_ID_CHARACTERS,
                ),
                categoryTitle = title,
                component = component,
                reason = (document.opt(KEY_REASON) as? String)
                    ?.take(DikcizCategoryProposals.MAXIMUM_REASON_CHARACTERS)
                    .orEmpty(),
                createdAt = createdAt,
                expiresAt = expiresAt,
            )
        }
    }
}

internal object DikcizCategoryProposals {
    const val FILE_NAME = "category-proposals.json"
    const val MAXIMUM_ROWS = 200
    const val MAXIMUM_PER_PROPOSE = 200
    const val MAXIMUM_REASON_CHARACTERS = 200
    const val EXPIRY_MILLISECONDS = 14L * 24 * 60 * 60 * 1000

    fun file(filesDir: File): File =
        File(File(filesDir, "control"), FILE_NAME)

    /** Cheap change stamp for the drawer pill cache key. */
    fun stamp(filesDir: File): String {
        val file = file(filesDir)
        return if (file.exists()) {
            "${file.length()}:${file.lastModified()}"
        } else {
            "absent"
        }
    }

    /**
     * Untrusted reason text, made safe to show: one line,
     * no control characters, trimmed. Markup stays literal
     * text; the sheet renders it in a plain TextView.
     */
    fun sanitizeReason(reason: String): String =
        reason.map { character ->
            if (character.isISOControl()) ' ' else character
        }.joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(MAXIMUM_REASON_CHARACTERS)

    /**
     * Rows still in force: unexpired, and (when the live
     * token set is known) still owned by a live token.
     * A null [liveTokenIds] means the token record could
     * not be read; expiry still applies and withdrawal is
     * deferred rather than guessed.
     */
    fun prune(
        rows: List<DikcizCategoryProposal>,
        now: Long,
        liveTokenIds: Set<String>?,
    ): List<DikcizCategoryProposal> = rows.filter { row ->
        row.expiresAt > now &&
            (row.tokenId == null || liveTokenIds == null ||
                row.tokenId in liveTokenIds)
    }

    fun load(file: File): List<DikcizCategoryProposal> {
        if (!file.exists()) return emptyList()
        val text = runCatching { file.readText() }.getOrNull()
            ?: return emptyList()
        val document = runCatching { JSONObject(text) }.getOrNull()
            ?: return emptyList()
        if (document.optInt("version", 0) != 1) return emptyList()
        val array = document.optJSONArray("proposals")
            ?: return emptyList()
        return (0 until minOf(array.length(), MAXIMUM_ROWS))
            .mapNotNull { index ->
                array.optJSONObject(index)
                    ?.let(DikcizCategoryProposal::fromJson)
            }
    }

    @Synchronized
    fun save(file: File, rows: List<DikcizCategoryProposal>) {
        val kept = rows.take(MAXIMUM_ROWS)
        if (kept.isEmpty()) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        val document = JSONObject()
            .put("version", 1)
            .put(
                "proposals",
                JSONArray(kept.map { it.toJson() }),
            )
        val temporary = File(file.parentFile, "$FILE_NAME.tmp")
        temporary.writeText(document.toString())
        if (!temporary.renameTo(file)) {
            file.writeText(document.toString())
            temporary.delete()
        }
    }

    /**
     * Read, prune (expiry + withdrawal) and persist the
     * pruning, so a withdrawn row cannot reappear.
     */
    @Synchronized
    fun live(
        file: File,
        now: Long,
        liveTokenIds: Set<String>?,
    ): List<DikcizCategoryProposal> {
        val rows = load(file)
        val kept = prune(rows, now, liveTokenIds)
        if (kept.size != rows.size) save(file, kept)
        return kept
    }

    /**
     * Append [newRows] after pruning. Returns the stored
     * rows, or null when the store cap would be exceeded:
     * the whole propose is refused rather than evicting
     * another client's waiting proposals.
     */
    @Synchronized
    fun add(
        file: File,
        newRows: List<DikcizCategoryProposal>,
        now: Long,
        liveTokenIds: Set<String>?,
    ): List<DikcizCategoryProposal>? {
        val existing = prune(load(file), now, liveTokenIds)
        if (existing.size + newRows.size > MAXIMUM_ROWS) {
            save(file, existing)
            return null
        }
        val all = existing + newRows
        save(file, all)
        return all
    }

    /** Remove rows by id; returns what was removed (for Undo). */
    @Synchronized
    fun remove(
        file: File,
        ids: Set<String>,
    ): List<DikcizCategoryProposal> {
        if (ids.isEmpty()) return emptyList()
        val rows = load(file)
        val removed = rows.filter { it.id in ids }
        if (removed.isNotEmpty()) {
            save(file, rows.filterNot { it.id in ids })
        }
        return removed
    }

    /** Put removed rows back after an Undo, if still in force. */
    @Synchronized
    fun restore(
        file: File,
        rows: List<DikcizCategoryProposal>,
        now: Long,
    ) {
        val kept = prune(rows, now, null)
        if (kept.isEmpty()) return
        val existing = load(file)
        val known = existing.mapTo(mutableSetOf()) { it.id }
        save(file, existing + kept.filterNot { it.id in known })
    }

    fun newId(): String = UUID.randomUUID().toString()

    /**
     * Why a proposed membership is skipped, or null when it
     * may be stored/shown. Hidden, archived and don't-learn
     * apps are skipped without naming them to the caller;
     * pinned, dismissed and excluded pairs keep the owner's
     * earlier decision; an app already in the category
     * needs no proposal. The same check runs at propose
     * time (reply counts the skips) and again when the
     * sheet is built (state may have moved since).
     */
    fun skipReason(
        configuration: HomeConfiguration,
        categoryId: String?,
        categoryTitle: String,
        component: String,
        ownPackageName: String,
    ): String? {
        val packageName = component.substringBefore('/')
        if (packageName == ownPackageName) return "ownApp"
        val blocked = configuration.frecency.hiddenPackages +
            configuration.frecency.dontLearnPackages
        if (packageName in blocked) return "hidden"
        val categories = DikcizCategories.effective(configuration)
        val existing = categoryId?.let { id ->
            categories.firstOrNull { it.id == id }
        } ?: categories.firstOrNull {
            it.title.equals(categoryTitle, ignoreCase = true)
        }
        if (categoryId != null && existing == null) {
            return "categoryGone"
        }
        val targetId = existing?.id
            ?: DikcizCategories.newCategoryId(categoryTitle, categories)
        if (existing != null && existing.components.any {
                dikcizCopyKey(it) == dikcizCopyKey(component)
            }
        ) {
            return "alreadyMember"
        }
        val decided =
            configuration.categoryOrganization.isPinned(
                targetId, component,
            ) || configuration.categoryOrganization.isDismissed(
                targetId, component,
            ) || configuration.drawerOrganization.isExcluded(
                targetId, component,
            )
        if (decided) return "decided"
        return null
    }

    /** A stored row as a review-sheet suggestion row. */
    fun suggestion(
        row: DikcizCategoryProposal,
        label: String,
    ): DikcizCategorySuggestion = DikcizCategorySuggestion(
        label = label,
        component = row.component,
        packageName = row.packageName,
        categoryId = row.categoryId,
        categoryTitle = if (row.categoryId != null) {
            row.categoryTitle
        } else {
            null
        },
        suggestedNewCategory = if (row.categoryId == null) {
            row.categoryTitle
        } else {
            null
        },
        score = 0,
        confidence = "none",
        reasons = listOfNotNull(row.reason.takeIf { it.isNotBlank() }),
        tier = DikcizCategoryTierV2.NONE,
        agentClient = row.clientName,
        agentProposalId = row.id,
    )
}

/**
 * The direct-write bypass guard for every other command.
 *
 * Closing `categoryManage` alone would leave the implicit
 * categories reachable: while `launcher.categories` is not
 * materialised, the effective categories are derived from
 * enabled app-group widgets, so adding, patching, deleting
 * or reordering those widgets (or their pages) through
 * ordinary layout commands would rewrite categories
 * without review. This freeze runs on the layout/config
 * save paths: a scoped token without an explicit
 * `command.categoryManage.action.*` direct grant may
 * change anything else, but the effective categories in
 * its saved result are restored to what they were before
 * (materialising the implicit list when a tile edit would
 * otherwise have moved it). Owner actors and explicit
 * direct-grant holders are untouched. Whole-configuration
 * replace and backup restore keep their own owner-level
 * grants and do not pass through here.
 */
internal object DikcizCategoryFreeze {
    fun mayWriteDirectly(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return true
        if (effective.isOwner) return true
        if (effective.kind != DikcizActorKind.ScopedToken) {
            return true
        }
        val access = effective.access ?: return false
        return listOf("create", "rename", "delete", "assign", "unassign")
            .any { action ->
                DikcizRemoteCapabilities.permits(
                    access,
                    "categoryManage",
                    JSONObject().put("action", action),
                )
            }
    }

    fun freeze(
        before: HomeConfiguration,
        after: HomeConfiguration,
        actor: DikcizActor?,
    ): HomeConfiguration {
        if (mayWriteDirectly(actor)) return after
        val beforeEffective = DikcizCategories.effective(before)
        if (after.categories == before.categories &&
            DikcizCategories.effective(after) == beforeEffective
        ) {
            return after
        }
        return DikcizCategories.withCategories(after, beforeEffective)
    }
}
