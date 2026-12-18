package org.fossify.home.dikciz

import java.util.UUID
import org.json.JSONObject

/**
 * T1a actor model (design R1/R7). Every entry point constructs an explicit
 * actor and enters the one pipeline in [DikcizActorPipeline]; a path that
 * cannot name its actor does not execute. The owner string on local
 * bindings is a label, never identity: identity comes from the in-process
 * call site that constructed the actor.
 */
internal enum class DikcizActorKind(val label: String) {
    OwnerUi("ownerUi"),
    OwnerToken("ownerToken"),
    ScopedToken("scopedToken"),
    Script("script"),
    HtmlWidget("htmlWidget"),
    CustomApp("customApp"),
    Rule("rule"),
    Gesture("gesture"),
    Job("job"),
    Playbook("playbook"),
    BridgeTermux("bridgeTermux"),
    BridgeTasker("bridgeTasker"),
    BridgeShare("bridgeShare"),
    ExternalFile("externalFile"),
    System("system"),
}

internal data class DikcizActor(
    val kind: DikcizActorKind,
    val id: String,
    /** Persisted automation-policy grants (script/rule actors). */
    val scriptGrants: Set<String> = emptySet(),
    /** Verified remote access (owner/scoped token actors). */
    val access: DikcizRemoteAccess? = null,
    /** Originating actor for wrappers (job/playbook); authority never widens. */
    val origin: DikcizActor? = null,
    /** Parent linkage for audit (job ID, wrapper command type). */
    val parent: String? = null,
    val readOnly: Boolean = false,
) {
    val label: String
        get() = when (kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken -> access?.id ?: id
            else -> kind.label + ":" + id
        }

    val isOwner: Boolean
        get() = kind == DikcizActorKind.OwnerUi || kind == DikcizActorKind.OwnerToken ||
            access?.isOwner == true

    /** The actor whose authority actually decides (wrappers delegate). */
    val effective: DikcizActor get() = origin?.effective ?: this

    /**
     * Full delegation lineage, outermost first: this actor plus
     * every origin it wraps. Dormant-grant suspension (T6 B5)
     * checks the whole lineage, so wrapping a suspended holder in
     * a job, playbook or owner-tap surface never launders it into
     * an unsuspended effective actor.
     */
    val lineage: List<DikcizActor>
        get() = listOf(this) + (origin?.lineage ?: emptyList())

    /**
     * Stable policy identity of the effective actor: rate limits,
     * confirmation/dry-run bindings and per-actor caps key on this,
     * never on a wrapper label (a fresh job/playbook id per call
     * would otherwise reset every budget and break every binding).
     * Owner-UI surfaces are one principal, so the surface name is
     * not part of the key; tokens key on their credential id.
     */
    val policyKey: String
        get() {
            val actor = effective
            return if (actor.kind == DikcizActorKind.OwnerUi) {
                "ownerUi"
            } else {
                actor.kind.label + ":" + actor.id
            }
        }

    companion object {
        fun ownerUi(surface: String) = DikcizActor(DikcizActorKind.OwnerUi, surface)

        fun token(access: DikcizRemoteAccess) = DikcizActor(
            if (access.isOwner) DikcizActorKind.OwnerToken else DikcizActorKind.ScopedToken,
            access.id,
            access = access,
        )

        fun script(id: String, grants: Set<String>) =
            DikcizActor(DikcizActorKind.Script, id, scriptGrants = grants)

        fun rule(id: String, grants: Set<String>) =
            DikcizActor(DikcizActorKind.Rule, id, scriptGrants = grants)

        fun htmlWidget(address: String) = DikcizActor(DikcizActorKind.HtmlWidget, address)

        fun customApp(id: String, readOnly: Boolean = false) =
            DikcizActor(DikcizActorKind.CustomApp, id, readOnly = readOnly)

        fun job(jobId: String, origin: DikcizActor) =
            DikcizActor(DikcizActorKind.Job, jobId, origin = origin, parent = jobId)

        fun system(component: String) = DikcizActor(DikcizActorKind.System, component)

        fun externalFile(source: String) = DikcizActor(DikcizActorKind.ExternalFile, source)
    }
}

/**
 * The single authorization pipeline: classification cell -> grant/token
 * rules -> read-only -> safe mode -> policy (T5, restrict-only).
 * Policy can only deny a call the earlier layers authorized; it has
 * no path to widen a grant. Probes ([allowsCommand]/[allowsAction])
 * evaluate policy in PROBE mode: no commits, no confirmations, no
 * audit. Execution checks commit rate/confirmation/dry-run state at
 * once per execution: claims are atomic under the policy lock and
 * re-checks of the same execution recognise their claim.
 *
 * Wrapper rule N1: any command carrying another command/action/operation
 * re-runs this pipeline for each inner type at execution time with the
 * originating actor propagated unchanged ([requireInnerCommand],
 * [requireAction]).
 */
internal object DikcizActorPipeline {
    const val ERROR_DENIED = "capability_denied"

    /**
     * Server-generated identity for one dispatch, minted at the
     * dispatch entry and threaded through the command object and
     * audit frame to every re-check of that dispatch. Claim
     * identity is never derived from the client-supplied
     * requestId: a client replaying the same requestId and
     * arguments is a new dispatch, so it claims a new rate slot
     * (and is denied once the budget is spent) and can never ride
     * the first dispatch's claimed approval.
     */
    fun newExecutionId(): String = "exec:" + UUID.randomUUID()

    fun requireCommand(
        actor: DikcizActor,
        type: String,
        request: JSONObject?,
        safeMode: Boolean? = DikcizRuntimeState.safeMode,
        recordAudit: Boolean = true,
        policyMode: DikcizPolicy.Mode =
            if (recordAudit) DikcizPolicy.Mode.EXECUTE else DikcizPolicy.Mode.PROBE,
        executionId: String? = null,
    ): DikcizCommandCell? {
        val effective = actor.effective
        // autoRequestPermissions prompts the owner: placed content and
        // unattended scripts/rules may never trigger owner prompts.
        // Owner and scoped-token recovery flows keep it.
        if (request?.optBoolean("autoRequestPermissions") == true &&
            effective.kind in setOf(
                DikcizActorKind.Script, DikcizActorKind.Rule,
                DikcizActorKind.HtmlWidget, DikcizActorKind.CustomApp,
                DikcizActorKind.Gesture,
            )
        ) {
            throw denied(type, "autoRequestPermissions is not available to ${effective.label}")
        }
        val cell = DikcizCommandRegistry.cellFor(type, DikcizCommandRegistry.selectors(type, request))
        if (safeMode == true && cell?.safeModeAllowed != true &&
            type != "tap"
        ) {
            throw denied(type, "safe mode blocks this operation")
        }
        // Settings tranche blockers 1/2/7: selector-aware phone-only
        // predicate, derived server-side from the patch keys, applied
        // BEFORE the owner branch so an owner token (or a nested
        // job/playbook/rule wrapping any origin, including owner UI)
        // can never satisfy a phone-only act. Only the direct phone
        // UI actor passes. Handler checks remain as defense in depth
        // for direct in-process execute paths that bypass dispatch.
        if (type in DikcizSettingsPolicy.CLASSIFIED_TYPES) {
            val snapshot = DikcizSettingsPolicy.liveSnapshot()
            val derived = DikcizSettingsPolicy.classify(type, request, snapshot)
            if (derived == DikcizSettingsPolicy.FieldClass.Unknown) {
                throw denied(type, "patch has unknown fields")
            }
            DikcizSettingsPolicy.fieldClassClaimError(type, request, derived)?.let {
                throw denied(type, it)
            }
            if (derived == DikcizSettingsPolicy.FieldClass.Enrolment &&
                actor.kind != DikcizActorKind.OwnerUi
            ) {
                throw denied(type, "enrolment fields are phone-only (owner UI)")
            }
        }
        if (DikcizSettingsPolicy.isPhoneOnly(
                type, request, DikcizSettingsPolicy.liveSnapshot(),
            ) && actor.kind != DikcizActorKind.OwnerUi
        ) {
            throw denied(type, "this operation is phone-only (owner UI)")
        }
        // Sensitive settings rows are owner-only/non-delegable:
        // explicit command.* grants are inert for scoped tokens and
        // script/widget/custom actors.
        if (type in DikcizSettingsPolicy.OWNER_ONLY_SETTINGS_TYPES &&
            effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw denied(type, "sensitive settings are owner-only")
        }
        // Policy authoring is owner-only and cannot be delegated:
        // explicit command.policy* grants and the commandPolicy
        // script bucket are inert, because a scoped holder rewriting
        // policy could remove restrictions on itself (widening in
        // effect). Confirmation is phone-UI only.
        if (type in DikcizPolicy.TYPES &&
            effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw denied(type, "policy commands are owner-only")
        }
        // T6: bridge administration, own-shortcut publishing and
        // the received-share inbox are owner-only and cannot be
        // delegated; explicit grants and the inert script buckets
        // (commandBridges/commandShareInbox) grant nothing.
        if (type in DikcizBridges.OWNER_ONLY_TYPES &&
            effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw denied(type, "bridge administration is owner-only")
        }
        // T7: privileged administration is owner-only and cannot
        // be delegated; explicit grants and the inert
        // commandPrivilegedAdmin script bucket grant nothing.
        if (type in DikcizPrivileged.OWNER_ONLY_TYPES &&
            effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw denied(type, "privileged administration is owner-only")
        }
        // T8: data-surface administration is owner-only and
        // cannot be delegated; explicit grants and the inert
        // commandDataSurfaceAdmin script bucket grant nothing.
        if (type in DikcizDataSurface.OWNER_ONLY_TYPES &&
            effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw denied(type, "data surface administration is owner-only")
        }
        // T9: playbook/machine activation is owner-only and cannot
        // be delegated; explicit grants and the inert
        // commandPlaybooksAdmin script bucket grant nothing.
        if (type in DikcizPlaybooks.OWNER_ONLY_TYPES &&
            effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw denied(type, "playbook activation is owner-only")
        }
        // T10: lifecycle administration is owner-only and cannot
        // be delegated; explicit grants and the inert
        // commandLifecycleAdmin script bucket grant nothing. A
        // token that could set the backup target or reaffirm
        // itself could authorise its own exfiltration.
        if (type in DikcizLifecycle.OWNER_ONLY_TYPES &&
            effective.kind !in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            throw denied(type, "lifecycle administration is owner-only")
        }
        when (effective.kind) {
            DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken -> {
                effective.access?.requireCommand(type, request)
                if (effective.readOnly) requireReadOnlyCell(type, cell)
                enforcePolicy(actor, type, request, cell, safeMode, policyMode, executionId)
                if (recordAudit) recordAuthorized(effective, type, request, cell)
                return cell
            }
            DikcizActorKind.ScopedToken -> {
                val access = effective.access ?: throw denied(type, "scoped token actor has no access")
                access.requireCommand(type, request)
                if (effective.readOnly) requireReadOnlyCell(type, cell)
                enforcePolicy(actor, type, request, cell, safeMode, policyMode, executionId)
                if (recordAudit) recordAuthorized(effective, type, request, cell)
                return cell
            }
            else -> Unit
        }
        val required = cell ?: throw denied(type, "unclassified or invalid selector")
        if (effective.readOnly && !required.readOnly) {
            throw DikcizAutomationRequestException(
                DikcizMcpControlPlane.ERROR_READ_ONLY_VIOLATION,
                "Read-only mode blocks this operation.",
            )
        }
        val allowed = when (effective.kind) {
            DikcizActorKind.Script, DikcizActorKind.Rule ->
                required.scriptGrant == null ||
                    required.scriptGrant in effective.scriptGrants ||
                    // Change-feed epoch grant: journal read/consumer
                    // commands accept commandChangeFeed (T2 epoch)
                    // or commandChangeFeedT4 (T4 epoch) as an
                    // alternative to legacy commandAudit. Configure
                    // (retention admin) is not included. The journal
                    // handler filters feed types by which epoch
                    // grant(s) the script holds and namespaces its
                    // consumers either way. (0.44.1: the T4 bucket
                    // previously unlocked nothing at the pipeline.)
                    (type in CHANGE_FEED_COMMANDS &&
                        ("commandChangeFeed" in effective.scriptGrants ||
                            "commandChangeFeedT4" in effective.scriptGrants)) ||
                    // commandDnd is the set bucket; it also reads.
                    // commandDnd.read alone never sets.
                    (type == "dndGet" &&
                        "commandDnd" in effective.scriptGrants)
            DikcizActorKind.HtmlWidget, DikcizActorKind.Gesture ->
                required.widgetAllowed && placedContentIntentSatisfied(type, request)
            DikcizActorKind.CustomApp -> required.customAppAllowed &&
                ownScopeSatisfied(effective, type, request) &&
                placedContentIntentSatisfied(type, request)
            DikcizActorKind.System -> systemAllowed(required)
            // Bridges, external files and bare wrappers have no command
            // authority of their own; they may only act through a validated
            // originating actor.
            else -> false
        }
        if (allowed) {
            enforcePolicy(actor, type, request, required, safeMode, policyMode, executionId)
            if (recordAudit) recordAuthorized(effective, type, request, required)
        }
        if (!allowed) {
            val grant = required.scriptGrant
            throw denied(
                type,
                if (grant != null && effective.kind in setOf(DikcizActorKind.Script, DikcizActorKind.Rule)) {
                    "automation policy does not grant $grant"
                } else {
                    "actor ${effective.label} may not run $type (${required.bucket})"
                },
            )
        }
        return required
    }

    /** N1: inner commands of a wrapper re-check with the originating actor. */
    fun requireInnerCommand(
        actor: DikcizActor,
        type: String,
        request: JSONObject?,
        safeMode: Boolean? = DikcizRuntimeState.safeMode,
        policyMode: DikcizPolicy.Mode = DikcizPolicy.Mode.EXECUTE,
        executionId: String? = null,
    ): DikcizCommandCell? = requireCommand(
        actor, type, request, safeMode,
        policyMode = policyMode, executionId = executionId,
    )

    private fun enforcePolicy(
        actor: DikcizActor,
        type: String,
        request: JSONObject?,
        cell: DikcizCommandCell?,
        safeMode: Boolean?,
        policyMode: DikcizPolicy.Mode,
        executionId: String?,
    ) {
        DikcizPolicy.enforce(
            DikcizPolicy.Call(
                actor = actor,
                commandType = type,
                action = null,
                request = request,
                readOnly = cell?.readOnly ?: false,
                family = cell?.policyFamily,
                selectors = DikcizPolicy.selectorsFor(type, request),
                safeMode = safeMode,
                // Explicit threaded identity wins; otherwise the
                // traced dispatch's frame identity for this type.
                // The client requestId is never claim identity.
                executionId = executionId
                    ?: DikcizAuditContext.executionIdFor(type),
            ),
            policyMode,
        )
    }

    fun requireAction(
        actor: DikcizActor,
        action: DikcizLuaAutomationAction,
        policyMode: DikcizPolicy.Mode = DikcizPolicy.Mode.EXECUTE,
        executionId: String? = null,
    ): DikcizActionCell {
        val cell = DikcizActionRegistry.cellFor(action)
            ?: throw denied(DikcizAutomationActionDocument.type(action), "unclassified automation action")
        val effective = actor.effective
        val allowed = when (effective.kind) {
            DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken -> true
            DikcizActorKind.ScopedToken -> {
                // Remote dispatch: the token must also hold the action's
                // remote-equivalent command grant, not only automationDispatch.
                val access = effective.access ?: false
                access is DikcizRemoteAccess && cell.remoteCommandType != null &&
                    DikcizRemotePolicy.permits(access, cell.remoteCommandType, cell.remoteRequest(action)) &&
                    access.rules.permits(cell.remoteCommandType, cell.remoteRequest(action))
            }
            DikcizActorKind.Script, DikcizActorKind.Rule ->
                cell.scriptCapability in effective.scriptGrants
            DikcizActorKind.HtmlWidget, DikcizActorKind.Gesture ->
                // Own-widget state/DOM patching: patchState arrives as
                // PatchWidget(source, {state}); a widget may patch only
                // itself, never another placed widget.
                (cell.widgetAllowed ||
                    action is DikcizLuaAutomationAction.PatchWidget ||
                    action is DikcizLuaAutomationAction.PatchDom) &&
                    ownWidgetTargetSatisfied(effective, action)
            DikcizActorKind.CustomApp -> cell.customAppAllowed
            DikcizActorKind.System -> false
            else -> false
        }
        if (!allowed) {
            throw denied(cell.action, "actor ${effective.label} may not run action ${cell.action} (${cell.bucket})")
        }
        DikcizPolicy.enforce(
            DikcizPolicy.Call(
                actor = actor,
                commandType = null,
                action = cell.action,
                request = cell.policyRequest(action),
                readOnly = false,
                family = cell.policyFamily,
                selectors = emptyMap(),
                safeMode = DikcizRuntimeState.safeMode,
                executionId = executionId,
                discriminator = cell.discriminator,
            ),
            policyMode,
        )
        return cell
    }

    /**
     * Capability probe only. A probe is not the traced command's
     * execution-time check, so it must never record audit
     * `authorizedBy` — probing the traced type itself (or a type a
     * handler checks for authority, e.g. configReplace inside
     * undoApply) would otherwise misattribute the outer row to the
     * probed grant.
     */
    fun allowsCommand(actor: DikcizActor, type: String, request: JSONObject?): Boolean = try {
        requireCommand(actor, type, request, recordAudit = false)
        true
    } catch (_: DikcizAutomationRequestException) {
        false
    }

    fun allowsAction(actor: DikcizActor, action: DikcizLuaAutomationAction): Boolean = try {
        requireAction(actor, action, DikcizPolicy.Mode.PROBE)
        true
    } catch (_: DikcizAutomationRequestException) {
        false
    }

    /**
     * Whether [actor] may read usage-ordered app data: exactly the
     * appCatalogue sort=foreground cell (DATA_READ.usage). Owner and
     * apps.read/explicit-usage tokens and commandDataRead.usage scripts
     * pass; a bare snapshot/screenshot holder (ui.read, ui.control,
     * screen.capture, commandUiControl) does not. A null actor fails
     * closed. Dock identity (ordered recents/frecents) is gated on this
     * everywhere it could leak: semantic and accessibility snapshots,
     * screenshots, and the dock long-press dialog.
     */
    /** Journal commands the commandChangeFeed script grant unlocks. */
    val CHANGE_FEED_COMMANDS = setOf(
        "eventJournalStatus", "eventJournalRead", "eventConsumerRead",
        "eventConsumerAck", "eventConsumersList", "eventConsumerForget",
    )

    /**
     * Whether [actor] may read agent-card titles/action IDs where
     * cards are attributed per actor: exactly the agentCardsList
     * cell (owner, agentCards.post bundle, explicit
     * command.agentCardsList, or script commandAgentCards), and
     * even then a non-owner sees only its own cards (agentCardsList
     * filtering, semantic-snapshot per-card check). A bare
     * ui.read/ui.control or commandUiControl holder does not. Null
     * fails closed. Card actions themselves are never automation
     * actions: they require a real owner touch on the home surface.
     * This binary grant must NOT gate whole-container surfaces;
     * see [mayReadAgentCardsOnScreen].
     */
    fun mayReadAgentCards(actor: DikcizActor?): Boolean {
        if (actor == null) return false
        if (actor.effective.isOwner) return true
        return allowsCommand(actor, "agentCardsList", JSONObject())
    }

    /**
     * Whether [actor] may read agent cards on whole-container
     * surfaces with no per-card actor attribution: the
     * accessibility tree and every screenshot path (display,
     * launcher window, image stream). Those surfaces render every
     * actor's cards together, so the binary [mayReadAgentCards]
     * grant would hand other actors' card titles/bodies/action
     * labels to any agentCardsList holder. Only the owner reads
     * them unredacted/unmasked; every non-owner, card grant or
     * not, gets all cards redacted/masked there and reads its own
     * cards through the per-actor semantic snapshot and
     * agentCardsList instead. Null fails closed.
     */
    fun mayReadAgentCardsOnScreen(actor: DikcizActor?): Boolean =
        actor?.effective?.isOwner == true

    fun mayReadUsage(actor: DikcizActor?): Boolean {
        if (actor == null) return false
        return allowsCommand(
            actor,
            DikcizAutomationControlPlane.TYPE_APP_CATALOGUE,
            JSONObject().put(DikcizAutomationControlPlane.KEY_SORT, "foreground"),
        )
    }

    /**
     * THE hidden-authority predicate (T3 review): every surface that
     * can name a hidden app gates on this one function — catalogue /
     * explain / analytics includeHidden handlers, intent catalogue,
     * state snapshot, semantic/accessibility snapshots, screenshots,
     * widgetGet/homeGet, provider catalogue, notifications, and the
     * remote policy/schema/result filters (which delegate here via
     * [DikcizRemotePolicy.maySeeHiddenRemote]). No surface re-derives
     * its own bundle list; that divergence is what let apps.read.v3
     * pass remote policy and then fail the handler's frecencyGet
     * probe.
     *
     * Authority is: the owner; a token holding apps.read.v3,
     * launcher.read.v3, launcher.edit.v4, explicit
     * command.frecencyGet, the all-operations command.appCatalogue
     * grant (documented exception: its scope is all accepted
     * catalogue arguments, includeHidden included), or explicit
     * command.configGet; or a script/rule holding commandFrecency
     * or commandConfig. The configGet/commandConfig inclusion is a
     * documented decision, not an oversight: configGet returns the
     * full configuration document, launcher.frecency (the hide
     * list) included, because stripping it would make a
     * get/replace round-trip silently delete the model. A config
     * reader therefore already holds the hide list, and this
     * predicate says so everywhere instead of pretending otherwise.
     * Pre-T3 bundles, sort-specific catalogue grants,
     * command.frecencyExplain/analytics alone, and
     * commandDataRead.usage / commandFrecencyRead scripts do NOT
     * pass. A null actor fails closed.
     */
    fun maySeeHidden(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken -> {
                val permissions = effective.access?.permissions ?: return false
                permissions.any { it in HIDDEN_AUTHORITY_PERMISSIONS }
            }
            DikcizActorKind.Script, DikcizActorKind.Rule ->
                effective.scriptGrants.any { it in HIDDEN_AUTHORITY_SCRIPT_GRANTS }
            else -> false
        }
    }

    private val HIDDEN_AUTHORITY_PERMISSIONS = setOf(
        DikcizRemotePolicy.PERMISSION_APPS_READ_V3,
        DikcizRemotePolicy.PERMISSION_APPS_READ_V4,
        DikcizRemotePolicy.PERMISSION_LAUNCHER_READ_V3,
        DikcizRemotePolicy.PERMISSION_LAUNCHER_EDIT_V4,
        "command.frecencyGet",
        "command.appCatalogue",
        "command.configGet",
    )

    private val HIDDEN_AUTHORITY_SCRIPT_GRANTS = setOf(
        "commandFrecency",
        "commandConfig",
    )

    /**
     * T4 private-state visibility (search file roots / web
     * template): owner, explicit command.searchProvidersGet token,
     * or a script/rule holding the searchProviders update bucket.
     * Bundle holders (launcher.read.v4/edit.v5) see counts only.
     * Query/execute buckets do not reveal private state. Null
     * fails closed.
     */
    fun maySeeSearchPrivateState(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken ->
                effective.access?.let {
                    DikcizRemoteCapabilities.permits(
                        it, "searchProvidersGet", null,
                    )
                } == true
            DikcizActorKind.Script, DikcizActorKind.Rule ->
                "commandSearchProviders.update" in effective.scriptGrants
            else -> false
        }
    }

    private fun explicitGrant(actor: DikcizActor?, type: String): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken ->
                effective.access?.let {
                    DikcizRemoteCapabilities.permits(it, type, null)
                } == true
            else -> false
        }
    }

    /**
     * DND authoring authority (T4 review B1): pinning a context
     * mode's DND portion and authoring a toggleDnd gesture mapping
     * are DND-set equivalents, so they require the owner, an
     * explicit command.dndSet token, or a script/rule holding
     * commandDnd — never launcher.edit.v5, commandContextModes or
     * commandGestures alone. Null fails closed.
     */
    fun mayAuthorDnd(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return explicitGrant(actor, "dndSet") ||
            (effective.kind in setOf(
                DikcizActorKind.Script, DikcizActorKind.Rule,
            ) && "commandDnd" in effective.scriptGrants)
    }

    /**
     * Whether a mode activation/deactivation by [actor] may apply
     * its DND portion. Authoring authority (above) plus the two
     * owner-presence paths: a real owner gesture (the mapping was
     * pinned by a DND-authorized save) and the system trigger
     * evaluator (the mode document was pinned likewise). A scoped
     * edit.v5 activation applies profile/theme/dock/quiet and
     * reports the DND portion skipped, never sets it.
     */
    fun mayApplyModeDnd(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        return mayAuthorDnd(actor) ||
            effective.kind == DikcizActorKind.Gesture ||
            effective.kind == DikcizActorKind.System
    }

    /**
     * Muse-open authoring authority (T6): posting an agent card
     * with an openMuse action, or otherwise authoring content
     * whose owner tap sends text to Muse, requires the owner, an
     * explicit command.museOpen token, or a script/rule holding
     * commandMuse. agentCards.post alone never gains it (G1).
     * Null fails closed.
     */
    fun mayOpenMuse(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return explicitGrant(actor, DikcizBridges.TYPE_MUSE_OPEN) ||
            (effective.kind in setOf(
                DikcizActorKind.Script, DikcizActorKind.Rule,
            ) && "commandMuse" in effective.scriptGrants)
    }

    fun requireAuthorDnd(actor: DikcizActor?, type: String) {
        if (!mayAuthorDnd(actor)) {
            throw denied(
                type,
                "DND authoring requires the owner, explicit " +
                    "command.dndSet, or the commandDnd script bucket; " +
                    "launcher.edit.v5 does not include it",
            )
        }
    }

    /**
     * Private search-state write authority (T4 review B1): custom
     * actions, file roots and the web template define what the
     * owner/search surface can execute and read, so writing them
     * requires the owner, a token holding BOTH explicit
     * command.searchProvidersUpdate and
     * command.searchProviderExecute, or a script/rule holding both
     * the update and execute buckets. launcher.edit.v5 alone can
     * edit provider enable/order only. Null fails closed.
     */
    fun mayWriteSearchPrivateState(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken ->
                explicitGrant(actor, "searchProvidersUpdate") &&
                    explicitGrant(actor, "searchProviderExecute")
            DikcizActorKind.Script, DikcizActorKind.Rule ->
                "commandSearchProviders.update" in effective.scriptGrants &&
                    "commandSearchProviders.execute" in effective.scriptGrants
            else -> false
        }
    }

    fun requireWriteSearchPrivateState(actor: DikcizActor?) {
        if (!mayWriteSearchPrivateState(actor)) {
            throw denied(
                "searchProvidersUpdate",
                "custom actions, file roots and the web template " +
                    "require the owner, explicit " +
                    "command.searchProvidersUpdate plus " +
                    "command.searchProviderExecute, or both search " +
                    "update and execute script buckets; " +
                    "launcher.edit.v5 does not include them",
            )
        }
    }

    /**
     * T4 trigger-value visibility (SSID/location): owner, explicit
     * command.contextModesGet token, or commandContextModes script.
     * Bundle holders see trigger kinds only.
     */
    fun maySeeTriggerValues(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken ->
                effective.access?.let {
                    DikcizRemoteCapabilities.permits(
                        it, "contextModesGet", null,
                    )
                } == true
            DikcizActorKind.Script, DikcizActorKind.Rule ->
                "commandContextModes" in effective.scriptGrants
            else -> false
        }
    }

    /**
     * Search-provider kind authority for a query caller: contacts
     * and files kinds are searched only when the caller holds the
     * matching data authority; other kinds are local catalogue
     * data. Owner searches everything enabled.
     */
    fun searchProviderKinds(
        actor: DikcizActor?,
    ): Set<DikcizSearchProviderKind>? {
        val effective = actor?.effective ?: return emptySet()
        if (effective.isOwner) return null
        val kinds = mutableSetOf(
            DikcizSearchProviderKind.Apps,
            DikcizSearchProviderKind.Settings,
            DikcizSearchProviderKind.Actions,
            DikcizSearchProviderKind.Web,
        )
        val permissions = effective.access?.permissions.orEmpty()
        if (DikcizRemotePolicy.PERMISSION_CONTACTS_READ in permissions ||
            "commandDataRead.contacts" in effective.scriptGrants
        ) {
            kinds += DikcizSearchProviderKind.Contacts
        }
        if (DikcizRemotePolicy.PERMISSION_FILES_READ in permissions ||
            "commandDataRead.files" in effective.scriptGrants
        ) {
            kinds += DikcizSearchProviderKind.Files
        }
        // T6: the Muse kind sends the query to another app on
        // execute, so it needs museOpen authority on top of the
        // search query/execute grants.
        if (mayOpenMuse(actor)) {
            kinds += DikcizSearchProviderKind.Muse
        }
        return kinds
    }

    /**
     * Handler gate for includeHidden variants, shared by every
     * handler so the per-bundle behaviour is unit-testable without
     * the activity. Throws capability_denied unless [maySeeHidden].
     */
    fun requireHiddenAuthority(actor: DikcizActor?) {
        if (!maySeeHidden(actor)) {
            throw denied(
                "includeHidden",
                "includeHidden requires frecency/hidden authority",
            )
        }
    }

    /**
     * Audit `authorizedBy` capture (§3.3): remote actors name the
     * grant that authorised the call; local actors name their kind
     * and, for scripts/rules, the bucket grant. Only the traced
     * command's own check records (see DikcizAuditContext), so
     * capability probes inside a handler cannot overwrite it.
     */
    private fun recordAuthorized(
        effective: DikcizActor,
        type: String,
        request: JSONObject?,
        cell: DikcizCommandCell?,
    ) {
        val authorizedBy = when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken ->
                effective.access?.let { DikcizRemotePolicy.authorize(it, type, request) }
                    ?: "owner"
            DikcizActorKind.Script, DikcizActorKind.Rule ->
                "local:" + effective.kind.label +
                    (cell?.scriptGrant?.let { ":$it" } ?: "")
            else -> "local:" + effective.kind.label
        }
        DikcizAuditContext.recordAuthorized(type, authorizedBy)
    }

    private fun requireReadOnlyCell(type: String, cell: DikcizCommandCell?) {
        if (cell?.readOnly != true) {
            throw DikcizAutomationRequestException(
                DikcizMcpControlPlane.ERROR_READ_ONLY_VIOLATION,
                "Read-only mode blocks this operation.",
            )
        }
    }

    /**
     * Narrow VIEW for placed content (B5): the only intent cell widgets
     * and custom apps may run is activity VIEW, and only with an
     * http/https data URI — no settings actions, no custom schemes into
     * exported components, no extras (the command carries none). This is
     * the same surface as launchApp/appAction launch, which placed
     * content already holds; anything broader is denied by cell.
     */
    private fun placedContentIntentSatisfied(type: String, request: JSONObject?): Boolean {
        if (type != "intent") return true
        val data = request?.optString("data").orEmpty()
        val scheme = data.substringBefore("://", "").lowercase()
        return scheme == "http" || scheme == "https"
    }

    private fun ownScopeSatisfied(actor: DikcizActor, type: String, request: JSONObject?): Boolean {
        if (type !in DikcizCommandRegistry.OWN_SCOPE_TYPES) return true
        val appId = request?.optString("appId").orEmpty()
        // Absent appId is bound to the caller by the dispatch site before
        // execution; a present appId must be the caller's own.
        return appId.isEmpty() || appId == actor.id
    }

    private fun ownWidgetTargetSatisfied(actor: DikcizActor, action: DikcizLuaAutomationAction): Boolean =
        when (action) {
            is DikcizLuaAutomationAction.PatchDom -> action.widgetAddress == actor.id
            is DikcizLuaAutomationAction.PatchWidget -> action.widgetAddress == actor.id
            else -> true
        }

    private fun systemAllowed(cell: DikcizCommandCell): Boolean =
        cell.bucket in setOf("NAVIGATION", "SEARCH_DOCS") ||
            (cell.bucket == "DATA_READ.deviceTelemetry" && cell.readOnly)

    private fun denied(type: String, reason: String) =
        DikcizAutomationRequestException(ERROR_DENIED, "$type denied: $reason")
}

/**
 * Automation-action registry (design R1): every action variant, partitioned
 * by its discriminators, mapped to classification bucket, the script
 * capability grant that authorises it, widget direct-action verdict,
 * remote-equivalent command grant and undo class. A tap on placed content
 * is not owner authorisation for a script-chosen action: direct actions run
 * as htmlWidget:<address> and only widget-allowed cells execute.
 */
internal data class DikcizActionCell(
    val action: String,
    val discriminator: String?,
    val bucket: String,
    val scriptCapability: String,
    val widgetAllowed: Boolean,
    val customAppAllowed: Boolean,
    val remoteCommandType: String?,
    val undoClass: String,
    val policyFamily: String,
) {
    /** Synthetic request for the remote-equivalent grant probe. */
    fun remoteRequest(action: DikcizLuaAutomationAction): JSONObject = when (action) {
        is DikcizLuaAutomationAction.AppAction ->
            JSONObject().put("action", action.action.persistedValue)
        is DikcizLuaAutomationAction.AccessibilityAction ->
            JSONObject().put("action", action.action)
        is DikcizLuaAutomationAction.SendSms ->
            JSONObject().put("recipient", action.recipient)
        // T7: remote dispatch of media/gesture/global actions
        // checks the new explicit selector grants, so the remote
        // request carries the discriminator.
        is DikcizLuaAutomationAction.MediaControl ->
            JSONObject().put("command", action.command.persistedValue)
                .put("packageName", action.packageName)
        is DikcizLuaAutomationAction.AccessibilityGesture ->
            JSONObject().put(
                "gesture", action.gesture.kind.persistedValue,
            )
        is DikcizLuaAutomationAction.AccessibilityGlobalAction ->
            JSONObject().put("action", action.action.persistedValue)
        else -> JSONObject()
    }

    /**
     * Policy binding request: the applied target of the action, so
     * confirmation/dry-run bindings and target selectors check the
     * mode/profile/page/app actually applied. Bodies, titles and
     * payload values never enter the binding.
     */
    fun policyRequest(action: DikcizLuaAutomationAction): JSONObject {
        val request = remoteRequest(action)
        when (action) {
            is DikcizLuaAutomationAction.SelectPage ->
                request.put("pageId", action.pageID)
            is DikcizLuaAutomationAction.PatchWidget ->
                request.put("widgetAddress", action.widgetAddress)
            is DikcizLuaAutomationAction.PatchDom ->
                request.put("widgetAddress", action.widgetAddress)
                    .put("selector", action.selector)
            is DikcizLuaAutomationAction.LaunchApp ->
                request.put("component", action.component)
            is DikcizLuaAutomationAction.AppAction ->
                request.put("component", action.component)
            is DikcizLuaAutomationAction.ExplicitIntent ->
                request.put("component", action.component)
                    .put("intentType", action.intentType.persistedValue)
                    .put("intentAction", action.action ?: JSONObject.NULL)
            is DikcizLuaAutomationAction.MediaControl ->
                request.put("packageName", action.packageName)
                    .put("command", action.command.persistedValue)
            is DikcizLuaAutomationAction.SetMediaVolume ->
                request.put("levelPercent", action.levelPercent)
            is DikcizLuaAutomationAction.EmitEvent ->
                request.put("eventName", action.eventName)
            is DikcizLuaAutomationAction.AccessibilityAction ->
                request.put("nodeID", action.nodeID)
            is DikcizLuaAutomationAction.AccessibilityGlobalAction ->
                request.put("action", action.action.persistedValue)
            is DikcizLuaAutomationAction.SwitchProfile ->
                request.put("profileId", action.profileID)
            is DikcizLuaAutomationAction.ActivateContextMode ->
                request.put("modeId", action.modeID)
            else -> Unit
        }
        return request
    }
}

internal object DikcizActionRegistry {
    private fun cell(
        action: String,
        discriminator: String?,
        bucket: String,
        scriptCapability: String,
        widget: Boolean,
        custom: Boolean = false,
        remote: String?,
        undo: String = "none",
        family: String,
    ) = DikcizActionCell(action, discriminator, bucket, scriptCapability, widget, custom, remote, undo, family)

    val CELLS: List<DikcizActionCell> = listOf(
        cell("selectPage", null, "NAVIGATION", "selectPage", widget = true, remote = "selectPage", family = "navigation"),
        cell("patchWidget", null, "LAUNCHER", "patchWidget", widget = false, remote = "widgetManage", undo = "snapshot", family = "layoutMutation"),
        cell("patchState", null, "LAUNCHER", "patchState", widget = true, custom = true, remote = null, undo = "snapshot", family = "layoutMutation"),
        cell("patchDom", null, "LAUNCHER", "patchDom", widget = true, remote = null, family = "layoutMutation"),
        cell("launchApp", null, "APPS", "launchApp", widget = true, remote = "launchApp", family = "apps"),
        cell("appAction", "launch", "APPS", "appAction", widget = true, remote = "appAction", family = "apps"),
        cell("appAction", "appInfo", "APPS", "appAction", widget = true, remote = "appAction", family = "apps"),
        cell("appAction", "addShortcut", "LAUNCHER", "appAction", widget = false, remote = "appAction", undo = "snapshot", family = "layoutMutation"),
        cell("appAction", "uninstall", "DEVICE_CONTROL", "appAction", widget = false, remote = "appAction", undo = "nonUndoable", family = "deviceControl"),
        cell("appAction", "forceStop", "DEVICE_CONTROL", "appAction", widget = false, remote = "appAction", undo = "nonUndoable", family = "deviceControl"),
        cell("postNotification", null, "DEVICE_CONTROL", "postNotification", widget = true, remote = null, family = "deviceControl"),
        cell("sendSms", null, "COMMS", "sendSms", widget = false, remote = "smsSend", undo = "nonUndoable", family = "smsSend"),
        cell("explicitIntent", null, "INTENT", "explicitIntent", widget = false, remote = "intent", family = "bridgeRun"),
        cell("emitEvent", null, "WRAPPER", "emitEvent", widget = false, custom = true, remote = null, family = "wrapper"),
        cell("mediaControl", null, "DATA_WRITE.media", "mediaControl", widget = true, remote = "mediaControl", family = "notificationAct"),
        cell("setMediaVolume", null, "DEVICE_CONTROL", "mediaVolume", widget = true, remote = null, undo = "inverse", family = "deviceControl"),
        cell("notificationControl", null, "DATA_WRITE.notifications", "notificationControl", widget = false, remote = "notificationManage", undo = "nonUndoable", family = "notificationAct"),
        cell("lockDevice", null, "DEVICE_CONTROL", "lockDevice", widget = true, remote = null, family = "deviceControl"),
        cell("accessibilityAction", null, "UI_CONTROL", "accessibilityAction", widget = false, remote = "accessibilityAction", family = "inputInjection"),
        cell("accessibilityGesture", null, "UI_CONTROL.gesture", "accessibilityGesture", widget = false, remote = "accessibilityGesture", family = "inputInjection"),
        cell("accessibilityGlobalAction", null, "UI_CONTROL.global", "accessibilityGlobalAction", widget = false, remote = "accessibilityGlobalAction", family = "inputInjection"),
        // T4 actions: widget direct actions denied (a tap on placed
        // content is not owner authorisation to switch layout/mode);
        // scripts need the new switchProfile/activateMode grants.
        cell("switchProfile", null, "LAUNCHER.profiles", "switchProfile", widget = false, remote = "profileSwitch", undo = "snapshot", family = "layoutMutation"),
        cell("activateContextMode", null, "LAUNCHER.contextModes", "activateMode", widget = false, remote = "contextModeActivate", undo = "snapshot", family = "layoutMutation"),
    )

    fun cellFor(action: DikcizLuaAutomationAction): DikcizActionCell? {
        val name = DikcizAutomationActionDocument.type(action)
        val discriminator = when (action) {
            is DikcizLuaAutomationAction.AppAction -> action.action.persistedValue
            else -> null
        }
        return CELLS.singleOrNull { it.action == name && it.discriminator == discriminator }
            ?: CELLS.singleOrNull { it.action == name && it.discriminator == null }
    }

    /** Action names with at least one cell; completeness is test-asserted. */
    val ACTIONS: Set<String> get() = CELLS.map(DikcizActionCell::action).toSet()
}

/**
 * Thread-local originating actor for in-process saves and dispatch.
 *
 * Activation authority is explicit and fail-closed: a null or unknown
 * actor NEVER activates, and no config save pins anything by itself.
 * Pinning happens only through an explicit owner activation action
 * naming the units (see DikcizActivationPins.activate). The thread-local
 * exists so hops that cannot carry the actor in a parameter (main-thread
 * dispatch, script runtimes) propagate it unchanged; every such hop must
 * capture and restore it with [withActor] / [capture].
 */
internal object DikcizActorContext {
    private val current = ThreadLocal<DikcizActor?>()
    fun current(): DikcizActor? = current.get()
    fun <T> withActor(actor: DikcizActor?, block: () -> T): T {
        val previous = current.get()
        current.set(actor)
        try {
            return block()
        } finally {
            current.set(previous)
        }
    }

    /** Capture the current actor for a hop to another thread. */
    fun capture(): DikcizActor? = current.get()

    /** Run [block] on the far side of a hop under the captured actor. */
    fun <T> withCaptured(actor: DikcizActor?, block: () -> T): T = withActor(actor, block)

    fun mayActivate(actor: DikcizActor?): Boolean =
        actor?.effective?.kind in setOf(DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken)

    fun mayActivate(): Boolean = mayActivate(current.get())
}
