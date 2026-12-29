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
    HtmlWidget("htmlWidget"),
    Gesture("gesture"),
    Job("job"),
    BridgeTermux("bridgeTermux"),
    BridgeTasker("bridgeTasker"),
    BridgeShare("bridgeShare"),
    ExternalFile("externalFile"),
    System("system"),
}

internal data class DikcizActor(
    val kind: DikcizActorKind,
    val id: String,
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

        fun htmlWidget(address: String) = DikcizActor(DikcizActorKind.HtmlWidget, address)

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
        // D29-9 (V-22): resolve shell route and reject contradictions
        // BEFORE classification, grant or policy checks, rewriting a
        // Root route to root=true (plus backend=root for shell) so
        // backend=root with root absent cannot bypass root=true checks.
        val canonicalRequest = if (
            request != null && type in DikcizShellRoute.SHELL_TYPES
        ) {
            DikcizShellRoute.canonicalize(type, request)
        } else {
            request
        }
        // autoRequestPermissions prompts the owner: placed content
        // may never trigger owner prompts.
        // Owner and scoped-token recovery flows keep it.
        if (canonicalRequest?.optBoolean("autoRequestPermissions") == true &&
            effective.kind in setOf(
                DikcizActorKind.HtmlWidget,
                DikcizActorKind.Gesture,
            )
        ) {
            throw denied(type, "autoRequestPermissions is not available to ${effective.label}")
        }
        val cell = DikcizCommandRegistry.cellFor(type, DikcizCommandRegistry.selectors(type, canonicalRequest))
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
            val derived = DikcizSettingsPolicy.classify(type, canonicalRequest, snapshot)
            if (derived == DikcizSettingsPolicy.FieldClass.Unknown) {
                throw denied(type, "patch has unknown fields")
            }
            DikcizSettingsPolicy.fieldClassClaimError(type, canonicalRequest, derived)?.let {
                throw denied(type, it)
            }
            if (derived == DikcizSettingsPolicy.FieldClass.Enrolment &&
                actor.kind != DikcizActorKind.OwnerUi
            ) {
                throw denied(
                    type,
                    "enrolment fields are phone-only (owner UI); open " +
                        DikcizSettingsPolicy.phoneOnlyPage(type),
                )
            }
        }
        if (DikcizSettingsPolicy.isPhoneOnly(
                type, canonicalRequest, DikcizSettingsPolicy.liveSnapshot(),
            ) && actor.kind != DikcizActorKind.OwnerUi
        ) {
            throw denied(
                type,
                "this operation is phone-only (owner UI); open " +
                    DikcizSettingsPolicy.phoneOnlyPage(type),
            )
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
                effective.access?.requireCommand(type, canonicalRequest)
                if (effective.readOnly) requireReadOnlyCell(cell)
                enforcePolicy(actor, type, canonicalRequest, cell, safeMode, policyMode, executionId)
                if (recordAudit) recordAuthorized(effective, type, canonicalRequest)
                return cell
            }
            DikcizActorKind.ScopedToken -> {
                val access = effective.access ?: throw denied(type, "scoped token actor has no access")
                access.requireCommand(type, canonicalRequest)
                if (effective.readOnly) requireReadOnlyCell(cell)
                enforcePolicy(actor, type, canonicalRequest, cell, safeMode, policyMode, executionId)
                if (recordAudit) recordAuthorized(effective, type, canonicalRequest)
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
            DikcizActorKind.HtmlWidget, DikcizActorKind.Gesture ->
                required.widgetAllowed && placedContentIntentSatisfied(type, canonicalRequest)
            DikcizActorKind.System -> systemAllowed(required)
            // Bridges, external files and bare wrappers have no command
            // authority of their own; they may only act through a validated
            // originating actor.
            else -> false
        }
        if (allowed) {
            enforcePolicy(actor, type, canonicalRequest, required, safeMode, policyMode, executionId)
            if (recordAudit) recordAuthorized(effective, type, canonicalRequest)
        }
        if (!allowed) {
            throw denied(
                type,
                "actor ${effective.label} may not run $type (${required.bucket})",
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
        action: DikcizAutomationAction,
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
            DikcizActorKind.HtmlWidget, DikcizActorKind.Gesture ->
                // Own-widget state/DOM patching: patchState arrives as
                // PatchWidget(source, {state}); a widget may patch only
                // itself, never another placed widget.
                (cell.widgetAllowed ||
                    action is DikcizAutomationAction.PatchWidget ||
                    action is DikcizAutomationAction.PatchDom) &&
                    ownWidgetTargetSatisfied(effective, action)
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

    fun allowsAction(actor: DikcizActor, action: DikcizAutomationAction): Boolean = try {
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

    /**
     * T4 private-state visibility (search file roots / web
     * template): owner or explicit command.searchProvidersGet token.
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
     * are DND-set equivalents, so they require the owner or an
     * explicit command.dndSet token — never launcher.edit.v5,
     * commandContextModes or
     * commandGestures alone. Null fails closed.
     */
    fun mayAuthorDnd(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return explicitGrant(actor, "dndSet")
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
     * explicit command.museOpen token. agentCards.post alone
     * never gains it (G1).
     * Null fails closed.
     */
    fun mayOpenMuse(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return explicitGrant(actor, DikcizBridges.TYPE_MUSE_OPEN)
    }

    fun requireAuthorDnd(actor: DikcizActor?, type: String) {
        if (!mayAuthorDnd(actor)) {
            throw denied(
                type,
                "DND authoring requires the owner or explicit " +
                    "command.dndSet; " +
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
     * command.searchProviderExecute. launcher.edit.v5 alone can
     * edit provider enable/order only. Null fails closed.
     */
    fun mayWriteSearchPrivateState(actor: DikcizActor?): Boolean {
        val effective = actor?.effective ?: return false
        if (effective.isOwner) return true
        return when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken ->
                explicitGrant(actor, "searchProvidersUpdate") &&
                    explicitGrant(actor, "searchProviderExecute")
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
                    "command.searchProviderExecute; " +
                    "launcher.edit.v5 does not include them",
            )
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
        if (DikcizRemotePolicy.PERMISSION_CONTACTS_READ in permissions) {
            kinds += DikcizSearchProviderKind.Contacts
        }
        if (DikcizRemotePolicy.PERMISSION_CALENDAR_READ in permissions) {
            kinds += DikcizSearchProviderKind.Calendar
        }
        if (DikcizRemotePolicy.PERMISSION_FILES_READ in permissions) {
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
    ) {
        val authorizedBy = when (effective.kind) {
            DikcizActorKind.OwnerToken, DikcizActorKind.ScopedToken ->
                effective.access?.let { DikcizRemotePolicy.authorize(it, type, request) }
                    ?: "owner"
            else -> "local:" + effective.kind.label
        }
        DikcizAuditContext.recordAuthorized(type, authorizedBy)
    }

    private fun requireReadOnlyCell(cell: DikcizCommandCell?) {
        if (cell?.readOnly != true) {
            throw DikcizAutomationRequestException(
                DikcizMcpControlPlane.ERROR_READ_ONLY_VIOLATION,
                "Read-only mode blocks this operation.",
            )
        }
    }

    /**
     * Narrow intents for placed content (B5): the only intent cells
     * widgets and custom apps may run are activity VIEW with an
     * http/https data URI and, since 0.95.0, activity SHOW_ALARMS
     * with no data at all (clock widget alarm tap) — no settings
     * actions, no custom schemes into exported components, no
     * extras (the command carries none). This is the same surface
     * as launchApp/appAction launch, which placed content already
     * holds; anything broader is denied by cell.
     */
    private fun placedContentIntentSatisfied(type: String, request: JSONObject?): Boolean {
        if (type != "intent") return true
        val data = request?.optString("data").orEmpty()
        if (request?.optString("action") ==
            DikcizCommandRegistry.INTENT_ACTION_SHOW_ALARMS
        ) {
            return data.isEmpty()
        }
        val scheme = data.substringBefore("://", "").lowercase()
        return scheme == "http" || scheme == "https"
    }


    private fun ownWidgetTargetSatisfied(actor: DikcizActor, action: DikcizAutomationAction): Boolean =
        when (action) {
            is DikcizAutomationAction.PatchDom -> action.widgetAddress == actor.id
            is DikcizAutomationAction.PatchWidget -> action.widgetAddress == actor.id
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
    val widgetAllowed: Boolean,
    val remoteCommandType: String?,
    val undoClass: String,
    val policyFamily: String,
) {
    /** Synthetic request for the remote-equivalent grant probe. */
    fun remoteRequest(action: DikcizAutomationAction): JSONObject = when (action) {
        is DikcizAutomationAction.AppAction ->
            JSONObject().put("action", action.action.persistedValue)
        is DikcizAutomationAction.AccessibilityAction ->
            JSONObject().put("action", action.action)
        // T7: remote dispatch of media/gesture/global actions
        // checks the new explicit selector grants, so the remote
        // request carries the discriminator.
        is DikcizAutomationAction.AccessibilityGesture ->
            JSONObject().put(
                "gesture", action.gesture.kind.persistedValue,
            )
        is DikcizAutomationAction.AccessibilityGlobalAction ->
            JSONObject().put("action", action.action.persistedValue)
        else -> JSONObject()
    }

    /**
     * Policy binding request: the applied target of the action, so
     * confirmation/dry-run bindings and target selectors check the
     * mode/profile/page/app actually applied. Bodies, titles and
     * payload values never enter the binding.
     */
    fun policyRequest(action: DikcizAutomationAction): JSONObject {
        val request = remoteRequest(action)
        when (action) {
            is DikcizAutomationAction.SelectPage ->
                request.put("pageId", action.pageID)
            is DikcizAutomationAction.PatchWidget ->
                request.put("widgetAddress", action.widgetAddress)
            is DikcizAutomationAction.PatchDom ->
                request.put("widgetAddress", action.widgetAddress)
                    .put("selector", action.selector)
            is DikcizAutomationAction.LaunchApp ->
                request.put("component", action.component)
            is DikcizAutomationAction.AppAction ->
                request.put("component", action.component)
            is DikcizAutomationAction.ExplicitIntent ->
                request.put("component", action.component)
                    .put("intentType", action.intentType.persistedValue)
                    .put("intentAction", action.action ?: JSONObject.NULL)
            is DikcizAutomationAction.EmitEvent ->
                request.put("eventName", action.eventName)
            is DikcizAutomationAction.AccessibilityAction ->
                request.put("nodeID", action.nodeID)
            is DikcizAutomationAction.AccessibilityGlobalAction ->
                request.put("action", action.action.persistedValue)
            is DikcizAutomationAction.SwitchProfile ->
                request.put("profileId", action.profileID)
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
        widget: Boolean,
        remote: String?,
        undo: String = "none",
        family: String,
    ) = DikcizActionCell(action, discriminator, bucket, widget, remote, undo, family)

    val CELLS: List<DikcizActionCell> = listOf(
        cell("selectPage", null, "NAVIGATION", widget = true, remote = "selectPage", family = "navigation"),
        cell("patchWidget", null, "LAUNCHER", widget = false, remote = "widgetManage", undo = "snapshot", family = "layoutMutation"),
        cell("patchDom", null, "LAUNCHER", widget = true, remote = null, family = "layoutMutation"),
        cell("launchApp", null, "APPS", widget = true, remote = "launchApp", family = "apps"),
        cell("appAction", "launch", "APPS", widget = true, remote = "appAction", family = "apps"),
        cell("appAction", "appInfo", "APPS", widget = true, remote = "appAction", family = "apps"),
        cell("appAction", "addShortcut", "LAUNCHER", widget = false, remote = "appAction", undo = "snapshot", family = "layoutMutation"),
        cell("appAction", "uninstall", "DEVICE_CONTROL", widget = false, remote = "appAction", undo = "nonUndoable", family = "deviceControl"),
        cell("appAction", "forceStop", "DEVICE_CONTROL", widget = false, remote = "appAction", undo = "nonUndoable", family = "deviceControl"),
        cell("postNotification", null, "DEVICE_CONTROL", widget = true, remote = null, family = "deviceControl"),
        cell("explicitIntent", null, "INTENT", widget = false, remote = "intent", family = "bridgeRun"),
        cell("emitEvent", null, "WRAPPER", widget = false, remote = null, family = "wrapper"),
        cell("notificationControl", null, "DATA_WRITE.notifications", widget = false, remote = "notificationManage", undo = "nonUndoable", family = "notificationAct"),
        cell("accessibilityAction", null, "UI_CONTROL", widget = false, remote = "accessibilityAction", family = "inputInjection"),
        cell("accessibilityGesture", null, "UI_CONTROL.gesture", widget = false, remote = "accessibilityGesture", family = "inputInjection"),
        cell("accessibilityGlobalAction", null, "UI_CONTROL.global", widget = false, remote = "accessibilityGlobalAction", family = "inputInjection"),
        // T4 actions: widget direct actions denied (a tap on placed
        // content is not owner authorisation to switch layout/mode);
        // scripts need the new switchProfile/activateMode grants.
        cell("switchProfile", null, "LAUNCHER.profiles", widget = false, remote = "profileSwitch", undo = "snapshot", family = "layoutMutation"),
    )

    fun cellFor(action: DikcizAutomationAction): DikcizActionCell? {
        val name = DikcizAutomationActionDocument.type(action)
        val discriminator = when (action) {
            is DikcizAutomationAction.AppAction -> action.action.persistedValue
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
