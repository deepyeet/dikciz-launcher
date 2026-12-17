package org.fossify.home.dikciz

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
 * rules -> read-only -> safe mode. Policy-DSL evaluation (T5) slots in
 * after safe mode; until then no policy layer exists to skip.
 *
 * Wrapper rule N1: any command carrying another command/action/operation
 * re-runs this pipeline for each inner type at execution time with the
 * originating actor propagated unchanged ([requireInnerCommand],
 * [requireAction]).
 */
internal object DikcizActorPipeline {
    const val ERROR_DENIED = "capability_denied"

    fun requireCommand(
        actor: DikcizActor,
        type: String,
        request: JSONObject?,
        safeMode: Boolean = false,
        recordAudit: Boolean = true,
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
        if (safeMode && cell?.safeModeAllowed != true && type != "tap") {
            throw denied(type, "safe mode blocks this operation")
        }
        when (effective.kind) {
            DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken -> {
                effective.access?.requireCommand(type, request)
                if (effective.readOnly) requireReadOnlyCell(type, cell)
                if (recordAudit) recordAuthorized(effective, type, request, cell)
                return cell
            }
            DikcizActorKind.ScopedToken -> {
                val access = effective.access ?: throw denied(type, "scoped token actor has no access")
                access.requireCommand(type, request)
                if (effective.readOnly) requireReadOnlyCell(type, cell)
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
                    // commands accept commandChangeFeed as an
                    // alternative to legacy commandAudit. Configure
                    // (retention admin) is not included. The journal
                    // handler filters feed types by which epoch
                    // grant(s) the script holds and namespaces its
                    // consumers either way.
                    (type in CHANGE_FEED_COMMANDS &&
                        "commandChangeFeed" in effective.scriptGrants)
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
        if (allowed && recordAudit) recordAuthorized(effective, type, request, required)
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
        safeMode: Boolean = false,
    ): DikcizCommandCell? = requireCommand(actor, type, request, safeMode)

    fun requireAction(actor: DikcizActor, action: DikcizLuaAutomationAction): DikcizActionCell {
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
        requireAction(actor, action)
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
     * or a script/rule holding the commandSearchProviders bucket
     * (which can already write that state). Bundle holders
     * (launcher.read.v4/edit.v5) see counts only. Null fails closed.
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
                "commandSearchProviders" in effective.scriptGrants
            else -> false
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
        else -> JSONObject()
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
        cell("mediaControl", null, "DEVICE_CONTROL", "mediaControl", widget = true, remote = null, family = "deviceControl"),
        cell("setMediaVolume", null, "DEVICE_CONTROL", "mediaVolume", widget = true, remote = null, undo = "inverse", family = "deviceControl"),
        cell("notificationControl", null, "DATA_WRITE.notifications", "notificationControl", widget = false, remote = "notificationManage", undo = "nonUndoable", family = "notificationAct"),
        cell("lockDevice", null, "DEVICE_CONTROL", "lockDevice", widget = true, remote = null, family = "deviceControl"),
        cell("accessibilityAction", null, "UI_CONTROL", "accessibilityAction", widget = false, remote = "accessibilityAction", family = "inputInjection"),
        cell("accessibilityGesture", null, "UI_CONTROL", "accessibilityGesture", widget = false, remote = null, family = "inputInjection"),
        cell("accessibilityGlobalAction", null, "UI_CONTROL", "accessibilityGlobalAction", widget = false, remote = null, family = "inputInjection"),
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
