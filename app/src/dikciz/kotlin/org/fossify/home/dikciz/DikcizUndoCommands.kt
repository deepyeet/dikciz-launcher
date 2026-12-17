package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Config diff, undo journal commands and audit configuration
 * (design §3.3–§3.5, R5). Undo entries are actor-bound: a non-owner
 * lists/previews/applies only its own entries (another actor's ID
 * reads as not-found); the owner may act on any. Applying an undo is
 * itself a journaled structural mutation (redoable), CAS-guarded by
 * a mandatory expectedCurrentRevision, and privilege-gated. A scoped
 * actor may apply only its own entry while the configuration has not
 * diverged from that entry's after-revision, and never when the
 * restore touches hard privilege (scripts/automation/unknown
 * namespaces/limits/logging): rolling back over intervening changes
 * to pages, widgets, chrome or home, or touching hard privilege at
 * all, requires owner or config authority. CAS alone is not
 * authority — a caller who can read the current revision could
 * otherwise name it and roll back someone else's work. Restored
 * scripts/policies stay inactive unless their activation pins
 * already match — undo never pins.
 */
internal object DikcizUndoCommands {
    const val TYPE_CONFIG_DIFF = "configDiff"
    const val TYPE_UNDO_LIST = "undoList"
    const val TYPE_UNDO_PREVIEW = "undoPreview"
    const val TYPE_UNDO_APPLY = "undoApply"
    val TYPES = setOf(
        TYPE_CONFIG_DIFF, TYPE_UNDO_LIST, TYPE_UNDO_PREVIEW, TYPE_UNDO_APPLY,
        DikcizAudit.TYPE_CONFIGURE,
    )

    private fun text(maximum: Int) = JSONObject().put("type", "string").put("maxLength", maximum)
    private fun integer(minimum: Int, maximum: Int) =
        JSONObject().put("type", "integer").put("minimum", minimum).put("maximum", maximum)
    private fun bool(default: Boolean = false) =
        JSONObject().put("type", "boolean").put("default", default)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            TYPE_CONFIG_DIFF, "dikciz_config_diff",
            "Diff configuration documents by stable ID (pages/widgets/scripts/automation matched by ID, so moves " +
                "read as moves). from defaults to current; fromRevision resolves a retained undo pre-image; to " +
                "defaults to current. fromRevision resolves only pre-images visible to the caller (own entries, " +
                "or any for the owner); another actor's pre-image reads as not-found. An invalid to document " +
                "returns valid=false with the validation error instead of throwing. Script/HTML sources diff as " +
                "hash+line counts unless includeSource and the caller is owner or holds configGet. Explicit " +
                "command.configDiff grant only; never part of launcher.read.",
            mapOf(
                "from" to JSONObject().put("type", "object"),
                "to" to JSONObject().put("type", "object"),
                "fromRevision" to text(80),
                "includeSource" to bool(),
            ),
        ),
        DikcizNativeCommands.Definition(
            TYPE_UNDO_LIST, "dikciz_undo_list",
            "List undo journal entries (metadata only, never documents), including privileged-domain (Shizuku facade) entries. Non-owners see only their own entries; " +
                "the owner sees all. Includes per-partition evicted counts so lost history is visible. " +
                "Explicit command.undoList grant only.",
            mapOf(
                "limit" to integer(1, 200),
                "offset" to integer(0, 1000000),
                "actor" to text(80),
            ),
        ),
        DikcizNativeCommands.Definition(
            TYPE_UNDO_PREVIEW, "dikciz_undo_preview",
            "Preview restoring one undo entry: structural config diff from current to the pre-image, " +
                "appliesCleanly/diverged, and the partial-scope notes (runtime state, provider bindings, assets " +
                "and activations are not restored). Privileged-domain entries preview through the Shizuku gate " +
                "and enrolment checks and report mayApply. Explicit command.undoPreview grant only.",
            mapOf("undoId" to text(36), "includeSource" to bool()),
            setOf("undoId"),
        ),
        DikcizNativeCommands.Definition(
            TYPE_UNDO_APPLY, "dikciz_undo_apply",
            "Apply one undo entry. Requires confirm=true and expectedCurrentRevision (mandatory CAS: the " +
                "structural revision you previewed against). The undo is itself journaled, so it can be undone. " +
                "Restoring scripts/automation/unknown namespaces requires owner or config authority. Restored " +
                "units stay inactive unless already pinned. Privileged-domain entries restore through the " +
                "forward operation's gate, enrolment, selector, policy, confirmation and cap checks and are " +
                "refused in safe mode. Explicit command.undoApply grant only.",
            mapOf(
                "undoId" to text(36),
                "confirm" to bool(),
                "expectedCurrentRevision" to text(80),
                "allowWithoutUndo" to bool(),
            ),
            setOf("undoId", "confirm", "expectedCurrentRevision"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizAudit.TYPE_CONFIGURE, "dikciz_activity_configure",
            "Configure audit retention (retentionDays 1..90, maximumRecords 100..100000) and optionally rotate " +
                "audit keys (new digest epoch; old chain keys retained for verification). Owner-only even for " +
                "explicit-grant holders. Explicit command.activityConfigure grant only.",
            mapOf(
                "retentionDays" to integer(1, 90),
                "maximumRecords" to integer(100, 100000),
                "rotateAuditKeys" to bool(),
            ),
            readOnly = false,
        ),
    )

    fun validate(type: String, request: JSONObject) {
        when (type) {
            TYPE_CONFIG_DIFF -> {
                if (request.has("from") && request.has("fromRevision")) {
                    DikcizNativeCommands.invalid("Provide from or fromRevision, not both")
                }
                request.optString("fromRevision").takeIf { it.isNotEmpty() }?.let {
                    if (!DikcizCanonicalJson.isRevision(it)) {
                        DikcizNativeCommands.invalid("fromRevision must be a sha256: revision")
                    }
                }
            }
            TYPE_UNDO_APPLY -> {
                if (request.opt("confirm") != true) {
                    DikcizNativeCommands.invalid("undoApply requires confirm=true")
                }
                if (!DikcizCanonicalJson.isRevision(
                        request.optString("expectedCurrentRevision"),
                    )
                ) {
                    DikcizNativeCommands.invalid(
                        "expectedCurrentRevision must be a sha256: revision",
                    )
                }
            }
            DikcizAudit.TYPE_CONFIGURE -> {
                if (!request.has("retentionDays") && !request.has("maximumRecords") &&
                    !request.optBoolean("rotateAuditKeys", false)
                ) {
                    DikcizNativeCommands.invalid(
                        "Provide retentionDays, maximumRecords or rotateAuditKeys",
                    )
                }
            }
        }
    }

    fun execute(context: Context, type: String, request: JSONObject, actor: DikcizActor?): JSONObject =
        try {
            when (type) {
                TYPE_CONFIG_DIFF -> configDiff(context, request, actor)
                TYPE_UNDO_LIST -> undoList(context, request, actor)
                TYPE_UNDO_PREVIEW -> undoPreview(context, request, actor)
                TYPE_UNDO_APPLY -> undoApply(context, request, actor)
                DikcizAudit.TYPE_CONFIGURE -> activityConfigure(request, actor)
                else -> DikcizNativeCommands.invalid()
            }
        } catch (exception: DikcizUndoException) {
            throw DikcizAutomationRequestException(exception.code, exception.message.orEmpty())
        }

    // ---- authority -------------------------------------------------

    private fun isOwner(actor: DikcizActor?) = actor?.effective?.isOwner == true

    private fun mayIncludeSource(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        return effective.isOwner ||
            DikcizActorPipeline.allowsCommand(effective, "configGet", null)
    }

    /**
     * Config authority for undo: a write grant (configReplace
     * class), never the configGet read grant. mayIncludeSource
     * gates source disclosure only; reusing it here let a
     * read-only config holder roll back diverged/hard-privilege
     * entries it could never have written.
     */
    internal fun hasConfigWriteAuthority(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        return effective.isOwner ||
            DikcizActorPipeline.allowsCommand(effective, "configReplace", null)
    }

    private fun visible(entry: DikcizUndoEntry, actor: DikcizActor?): Boolean =
        isOwner(actor) || entry.actorLabel == actor?.effective?.label

    /**
     * Undo-apply authority, pure for tests. Owner/config authority
     * may restore anything visible. A scoped actor (own entry only,
     * enforced by visibility) may restore only while non-diverged —
     * current still equals the entry's after-revision, so no
     * intervening work is rolled back — and only when the restore
     * touches no hard privilege.
     */
    internal fun mayApplyUndo(
        owner: Boolean,
        configAuthority: Boolean,
        diverged: Boolean,
        hardPrivilege: Boolean,
    ): Boolean = owner || configAuthority || (!diverged && !hardPrivilege)

    private fun journal(context: Context) = DikcizUndo.attach(context.filesDir)

    private fun entryOrNotFound(
        context: Context,
        undoId: String,
        actor: DikcizActor?,
    ): DikcizUndoEntry {
        val entry = journal(context).entry(undoId)
        if (entry == null || !visible(entry, actor)) {
            DikcizNativeCommands.failure(
                DikcizNativeCommands.ERROR_NOT_FOUND, "Undo entry not found",
            )
        }
        return entry
    }

    private fun currentDocument(context: Context): JSONObject {
        val store = HomeConfigStore(context)
        if (!store.hasSharedStorageAccess()) {
            DikcizNativeCommands.failure(
                "native_permission_sharedStorage",
                "Shared-storage access is required to read the current configuration",
            )
        }
        return store.currentDocumentOrNull()
            ?: DikcizNativeCommands.failure(
                "configuration_unavailable", "Current configuration is unreadable",
            )
    }

    // ---- configDiff ------------------------------------------------

    private fun configDiff(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        val store = HomeConfigStore(context)
        val includeSource = request.optBoolean("includeSource", false) &&
            mayIncludeSource(actor)
        val from: JSONObject = when {
            request.has("fromRevision") -> {
                val revision = request.getString("fromRevision")
                // Actor visibility, same as undo list/preview/apply:
                // another actor's pre-image reads as not-found.
                journal(context).preimageForRevision(revision) { visible(it, actor) }
                    ?.second
                    ?: DikcizNativeCommands.failure(
                        DikcizNativeCommands.ERROR_NOT_FOUND,
                        "No retained undo pre-image for that revision",
                    )
            }
            request.has("from") -> request.getJSONObject("from")
            else -> currentDocument(context)
        }
        val to: JSONObject = if (request.has("to")) {
            request.getJSONObject("to")
        } else {
            currentDocument(context)
        }
        // Client-supplied documents get the strict parser; current and
        // journal pre-images are trusted. An invalid `to` is a result,
        // not an opaque throw (§3.5).
        if (request.has("to")) {
            try {
                store.validateConfigurationDocument(to)
            } catch (exception: HomeConfigException) {
                return JSONObject()
                    .put("valid", false)
                    .put("error", exception.message ?: "Invalid configuration document")
                    .put(
                        "fromRevision",
                        DikcizCanonicalJson.structuralRevision(from),
                    )
            }
        }
        if (request.has("from")) {
            try {
                store.validateConfigurationDocument(from)
            } catch (exception: HomeConfigException) {
                return JSONObject()
                    .put("valid", false)
                    .put("error", exception.message ?: "Invalid configuration document")
                    .put("fromRevision", JSONObject.NULL)
            }
        }
        return DikcizConfigDiff.diff(from, to, includeSource)
            .put("valid", true)
            .put("sourceIncluded", includeSource)
    }

    // ---- undo ------------------------------------------------------

    private fun undoList(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        val journal = journal(context)
        var entries = journal.entries().filter { visible(it, actor) }
        // T7: privileged-domain entries (private state, never in
        // the config journal) merge into the same list with the
        // same actor visibility.
        DikcizPrivileged.attach(context)
        var privileged = DikcizPrivileged.state().undoEntries.filter {
            isOwner(actor) || it.actorLabel == actor?.effective?.label
        }
        request.optString("actor").takeIf { it.isNotEmpty() }?.let { filter ->
            privileged = privileged.filter { it.actorLabel == filter }
        }
        request.optString("actor").takeIf { it.isNotEmpty() }?.let { filter ->
            // The actor filter can only narrow the caller's visible set.
            entries = entries.filter { it.actorLabel == filter }
        }
        val limit = request.optInt("limit", DikcizNativeCommands.DEFAULT_LIMIT)
        val offset = request.optInt("offset", 0)
        val evicted = journal.evictedCounts().filterKeys { partition ->
            isOwner(actor) || partition == partitionOf(actor)
        }
        val merged = (entries.map { it.at to it.toJson() } +
            privileged.map { it.at to it.metadataJson() })
            .sortedByDescending { it.first }
        return JSONObject()
            .put(
                "items",
                JSONArray(merged.drop(offset).take(limit).map { it.second }),
            )
            .put("total", merged.size)
            .put("offset", offset).put("limit", limit)
            .put("hasMore", offset.toLong() + limit < merged.size)
            .put(
                "evictedCounts",
                JSONObject().apply { evicted.forEach { (key, value) -> put(key, value) } },
            )
    }

    private fun partitionOf(actor: DikcizActor?): String =
        DikcizUndoContext.fromActor(actor, TYPE_UNDO_LIST).partition

    private fun scopeNotes(): JSONArray = JSONArray(
        listOf(
            "runtimeStateNotRestored",
            "providerBindingsNotRestored",
            "assetsNotRestored",
            "activationsNotRestored",
            "securityPolicyNotRestored",
        ),
    )

    private fun privilegedEntry(
        context: Context,
        undoId: String,
        actor: DikcizActor?,
    ): DikcizPrivileged.UndoEntry? {
        DikcizPrivileged.attach(context)
        val entry = DikcizPrivileged.undoEntry(undoId) ?: return null
        return if (isOwner(actor) ||
            entry.actorLabel == actor?.effective?.label
        ) {
            entry
        } else {
            null
        }
    }

    private fun undoPreview(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        privilegedEntry(context, request.getString("undoId"), actor)
            ?.let { entry ->
                // Preview is a privileged state read: gate,
                // dormant suspension and enrolment apply exactly
                // as for privilegedState, so a retained entry
                // cannot be used to probe live state after the
                // gate closes or the target is unenrolled.
                DikcizPrivileged.requireShizuku(actor)
                val forward = DikcizPrivilegedExecution
                    .undoForwardRequest(entry)
                if (forward != null) {
                    DikcizPrivilegedExecution
                        .requireUndoForwardTarget(entry, forward)
                }
                val live = DikcizPrivilegedExecution
                    .liveState(context, entry)
                val currentRevision = live?.let { entry.revisionOf(it) }
                return JSONObject()
                    .put("undoId", entry.undoId)
                    .put("entry", entry.metadataJson())
                    .put("domain", "privileged")
                    .put(
                        "currentRevision",
                        currentRevision ?: JSONObject.NULL,
                    )
                    .put(
                        "appliesCleanly",
                        currentRevision ==
                            entry.revisionOf(entry.after),
                    )
                    .put(
                        "diverged",
                        currentRevision !=
                            entry.revisionOf(entry.after),
                    )
                    .put(
                        "mayApply",
                        forward != null &&
                            DikcizRuntimeState.safeMode != true &&
                            (isOwner(actor) ||
                                entry.actorLabel ==
                                actor?.effective?.label) &&
                            actor?.effective?.let { effective ->
                                DikcizActorPipeline.allowsCommand(
                                    effective, entry.operation, forward,
                                )
                            } == true,
                    )
                    .put("scopeNotes", scopeNotes())
            }
        val entry = entryOrNotFound(context, request.getString("undoId"), actor)
        val current = currentDocument(context)
        val preimage = journal(context).preimage(entry)
        val currentRevision = DikcizCanonicalJson.structuralRevision(current)
        val includeSource = request.optBoolean("includeSource", false) &&
            mayIncludeSource(actor)
        return JSONObject()
            .put("undoId", entry.undoId)
            .put("entry", entry.toJson())
            .put("currentRevision", currentRevision)
            .put("appliesCleanly", currentRevision == entry.afterRevision)
            .put("diverged", currentRevision != entry.afterRevision)
            .put("touchesPrivilege", DikcizConfigDiff.touchesPrivilege(current, preimage))
            .put(
                "touchesHardPrivilege",
                DikcizConfigDiff.touchesHardPrivilege(current, preimage),
            )
            .put(
                "mayApply",
                mayApplyUndo(
                    owner = isOwner(actor),
                    configAuthority = hasConfigWriteAuthority(actor),
                    diverged = currentRevision != entry.afterRevision,
                    hardPrivilege = DikcizConfigDiff.touchesHardPrivilege(current, preimage),
                ),
            )
            .put("diff", DikcizConfigDiff.diff(current, preimage, includeSource))
            .put("scopeNotes", scopeNotes())
    }

    private fun undoApply(context: Context, request: JSONObject, actor: DikcizActor?): JSONObject {
        privilegedEntry(context, request.getString("undoId"), actor)
            ?.let { entry ->
                // Privileged undo authority: owner, or the entry's
                // own actor. The forward operation's selector
                // grant and policy are rechecked inside applyUndo
                // on the synthesised forward request (a null-request
                // probe here could not see the action/package
                // selectors); enrolment, confirmation and caps
                // likewise run there.
                val ownEntry =
                    entry.actorLabel == actor?.effective?.label
                if (!isOwner(actor) && !ownEntry) {
                    throw DikcizAutomationRequestException(
                        "undo_privilege_denied",
                        "Privileged undo requires the owner or the " +
                            "entry's own actor",
                    )
                }
                return DikcizPrivilegedExecution.applyUndo(
                    context, entry, actor,
                    request.getString("expectedCurrentRevision"),
                )
            }
        val entry = entryOrNotFound(context, request.getString("undoId"), actor)
        if (entry.state !in setOf(
                DikcizUndoJournal.STATE_COMMITTED, DikcizUndoJournal.STATE_RECOVERED,
            )
        ) {
            DikcizNativeCommands.failure(
                "undo_not_available",
                "Undo entry is ${entry.state} and cannot be applied",
            )
        }
        val store = HomeConfigStore(context)
        val current = currentDocument(context)
        val preimage = journal(context).preimage(entry)
        val currentRevision = DikcizCanonicalJson.structuralRevision(current)
        val diverged = currentRevision != entry.afterRevision
        val hardPrivilege = DikcizConfigDiff.touchesHardPrivilege(current, preimage)
        if (!mayApplyUndo(
                owner = isOwner(actor),
                configAuthority = hasConfigWriteAuthority(actor),
                diverged = diverged,
                hardPrivilege = hardPrivilege,
            )
        ) {
            throw DikcizAutomationRequestException(
                "undo_privilege_denied",
                if (hardPrivilege) {
                    "Restoring this entry changes scripts/automation/unknown " +
                        "namespaces, limits or logging and requires owner or " +
                        "config authority"
                } else {
                    "Configuration has diverged from this entry; a scoped actor " +
                        "may undo only its own non-diverged entry. Rolling back " +
                        "over intervening changes requires owner or config authority"
                },
            )
        }
        // Selected page: structural pre-images strip it; re-add the
        // recorded before-selection (shared with crash recovery).
        val restore = try {
            DikcizUndoJournal.restoreDocument(entry, preimage)
        } catch (exception: DikcizUndoException) {
            DikcizNativeCommands.failure(
                "undo_unavailable", exception.message ?: "Undo pre-image is incomplete",
            )
        }
        val selectedPage = restore.getJSONObject("launcher").getJSONObject("home")
            .getString("selectedPageId")
        val providerChanges = providerBindingChanges(current, restore)
        val undoContext = DikcizUndoContext.fromActor(
            actor,
            TYPE_UNDO_APPLY,
            summary = "Undo ${entry.commandType} (${entry.undoId})",
            expectedRevision = request.getString("expectedCurrentRevision"),
            allowWithoutUndo = request.optBoolean("allowWithoutUndo", false),
        )
        val restored = try {
            store.replaceConfigurationDocument(restore, undoContext)
        } catch (exception: HomeConfigException) {
            DikcizNativeCommands.failure(
                "configuration_invalid", exception.message ?: "Undo pre-image is invalid",
            )
        }
        val restoredDocument = store.configurationDocument(restored)
        val restoredRevision = DikcizCanonicalJson.structuralRevision(restoredDocument)
        val redoEntry = journal(context).entries()
            .firstOrNull { it.afterRevision == restoredRevision && it.undoId != entry.undoId }
        val partial = providerChanges.isNotEmpty()
        return JSONObject()
            .put(
                "state",
                when {
                    DikcizRuntimeState.safeMode == true -> "saved_pending_restart"
                    partial -> "partial"
                    else -> "applied"
                },
            )
            .put("undoId", entry.undoId)
            .put("redoUndoId", redoEntry?.undoId ?: JSONObject.NULL)
            .put("configRevision", restoredRevision)
            .put(
                "configFullRevision",
                DikcizCanonicalJson.fullRevision(restoredDocument),
            )
            .put("selectedPageId", selectedPage)
            .put("selectedPageRestored", selectedPage == entry.beforeSelectedPageId)
            .put("providerBindingsChanged", JSONArray(providerChanges))
            .put("scopeNotes", scopeNotes())
            .put(
                "message",
                "Restored units stay inactive unless already pinned; " +
                    "runtime state, provider bindings, assets and security policy are not restored.",
            )
    }

    /** Provider widgets whose Android appWidgetId binding would change. */
    private fun providerBindingChanges(current: JSONObject, restore: JSONObject): List<String> {
        fun bindings(document: JSONObject): Map<String, Int> {
            val result = mutableMapOf<String, Int>()
            val pages = document.optJSONObject("launcher")?.optJSONObject("home")
                ?.optJSONArray("pages") ?: return result
            for (pageIndex in 0 until pages.length()) {
                val widgets = pages.optJSONObject(pageIndex)?.optJSONArray("widgets")
                    ?: continue
                for (widgetIndex in 0 until widgets.length()) {
                    val widget = widgets.optJSONObject(widgetIndex) ?: continue
                    if (widget.optString("type") == "provider" && widget.has("appWidgetId")) {
                        result[widget.optString("id")] = widget.optInt("appWidgetId")
                    }
                }
            }
            return result
        }
        val currentBindings = bindings(current)
        val restoreBindings = bindings(restore)
        return (currentBindings.keys + restoreBindings.keys)
            .filter { currentBindings[it] != restoreBindings[it] }
            .sorted()
    }

    // ---- audit configure -------------------------------------------

    private fun activityConfigure(request: JSONObject, actor: DikcizActor?): JSONObject {
        if (!isOwner(actor)) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "activityConfigure is owner-only",
            )
        }
        return DikcizAudit.configure(request)
    }
}
