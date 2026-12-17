package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Process-wide runtime facts the home activity owns (instance ID,
 * safe mode, selected/home page, transport endpoints) for handlers
 * that run off the activity. Unknown stays unknown: fields are null
 * until the activity publishes them, and capabilities reports null
 * rather than inventing `safeMode:false` or a listening claim.
 */
internal object DikcizRuntimeState {
    @Volatile var instanceId: String? = null
    @Volatile var safeMode: Boolean? = null
    @Volatile var selectedPageId: String? = null
    @Volatile var homePageId: String? = null
    @Volatile var transports: JSONObject? = null
    @Volatile var profileId: String? = null
    @Volatile var contextModeId: String? = null

    fun publishProfileMode(profileId: String?, contextModeId: String?) {
        this.profileId = profileId
        this.contextModeId = contextModeId
    }

    fun publishSelection(selectedPageId: String?, homePageId: String?) {
        this.selectedPageId = selectedPageId
        this.homePageId = homePageId
    }
}

/**
 * Capabilities endpoint (design §3.1): one call to learn what this
 * build can do, what is blocked and by what, and what the caller may
 * use. The result is built from explicit per-actor field allowlists —
 * never a full owner document with fields deleted for scoped callers
 * (fail-closed: a field not listed for the actor class does not
 * exist in their result).
 *
 * Grant decision (§14.1 unresolved in the design): explicit
 * `command.capabilities` only, NOT a BASE_TOOLS addition. Every
 * existing token keeps exactly its current surface.
 */
internal object DikcizCapabilities {
    const val TYPE = "capabilities"

    private data class Feature(
        val id: String,
        val tools: List<String>,
        val requirements: List<String> = emptyList(),
        val bridge: String? = null,
    )

    /**
     * Static feature registry: stable append-only IDs mapped to the
     * tools that exercise the feature and the device-access
     * requirements that block it.
     */
    private val FEATURES = listOf(
        Feature(
            "launcher.structure",
            listOf("homeGet", "widgetGet", "pageManage", "widgetManage", "addWidget"),
            listOf("sharedStorage"),
        ),
        Feature(
            "configuration",
            listOf("configGet", "configReplace", "configSeed", "configValidate", "reset"),
            listOf("sharedStorage"),
        ),
        Feature("configuration.diff", listOf("configDiff"), listOf("sharedStorage")),
        Feature(
            "configuration.undo",
            listOf("undoList", "undoPreview", "undoApply"),
            listOf("sharedStorage"),
        ),
        Feature(
            "audit",
            listOf("activityRead", "activityConfigure", "resourceUsage"),
        ),
        Feature("state.snapshot", listOf("stateSnapshot", "stateDiff")),
        Feature("presence", listOf("presenceGet")),
        Feature(
            "policy",
            listOf(
                "policyGet", "policyUpdate", "policyValidate",
                "policySimulate", "policyConfirm",
            ),
        ),
        Feature("wake", listOf("wake", "keepAwake", "keepAwakeRelease")),
        Feature(
            "apps.catalogue",
            listOf("appCatalogue", "appIcon", "packageInfo"),
        ),
        Feature(
            "apps.usage",
            listOf("appCatalogue"),
            listOf("usageAccess"),
        ),
        Feature(
            "notifications",
            listOf(
                "notificationsList", "notificationManage",
                "mediaSessionsList", "notificationsImportant",
                "mediaControl",
            ),
            listOf("notificationListener"),
            bridge = "notificationGate",
        ),
        Feature(
            "ui.accessibility",
            listOf(
                "accessibilitySnapshot", "accessibilityAction",
                "accessibilityGesture", "accessibilityGlobalAction",
            ),
            listOf("accessibility"),
            bridge = "accessibilityGate",
        ),
        Feature(
            "content.providers",
            listOf("contentQuery", "contentWrite", "contentBatch", "nativeDataStatus"),
        ),
        Feature("actions.verified", listOf("verifiedAction")),
        Feature(
            "launcher.layoutBatch", listOf("layoutApply"),
            listOf("sharedStorage"),
        ),
        Feature("apps.intentCatalogue", listOf("intentCatalogue")),
        Feature(
            "apps.frecency",
            listOf("frecencyGet", "frecencyUpdate", "frecencyExplain", "appCatalogue"),
            listOf("usageAccess"),
        ),
        Feature(
            "apps.usageAnalytics",
            listOf("usageAnalytics"),
            listOf("usageAccess"),
        ),
        Feature(
            "changeFeed",
            listOf(
                "eventJournalStatus", "eventJournalRead",
                "eventConsumerRead", "eventConsumerAck",
                "eventConsumersList", "eventConsumerForget",
            ),
        ),
        Feature(
            "agentCards",
            listOf(
                "agentCardPost", "agentCardsList", "agentCardManage",
                "agentCardsPolicy",
            ),
        ),
        Feature(
            "launcher.gestures",
            listOf("gesturesGet", "gesturesUpdate"),
            listOf("sharedStorage"),
        ),
        Feature(
            "launcher.searchProviders",
            listOf(
                "searchProvidersGet", "searchProvidersUpdate",
                "searchProvidersQuery", "searchProviderExecute",
            ),
        ),
        Feature(
            "launcher.profiles",
            listOf("profilesList", "profileSwitch", "profilesUpdate"),
            listOf("sharedStorage"),
        ),
        Feature(
            "launcher.contextModes",
            listOf(
                "contextModesGet", "contextModesUpdate",
                "contextModeActivate",
            ),
            listOf("sharedStorage"),
        ),
        Feature(
            "device.dnd",
            listOf("dndGet", "dndSet"),
            listOf("notificationPolicy"),
        ),
        Feature(
            "bridge.shizuku",
            listOf(
                "shizukuStatus", "privilegedState",
                "privilegedAppState", "privilegedPermission",
                "privilegedAppops", "privilegedRole",
                "privilegedSetting",
            ),
            bridge = "shizukuGate",
        ),
        // T6 bridges: state reflects private enablement; scoped
        // callers see a bridge feature only when they can call one
        // of its tools (fail-closed allowlist view unchanged).
        Feature(
            "bridge.termux",
            listOf("termuxStatus", "termuxRun"),
            bridge = "termux",
        ),
        Feature(
            "bridge.tasker",
            listOf("taskerRun"),
            bridge = "tasker",
        ),
        Feature(
            "bridge.muse",
            listOf("museStatus", "museOpen"),
            bridge = "muse",
        ),
        Feature(
            "bridge.share",
            listOf("shareSend"),
            bridge = "share",
        ),
        Feature(
            "bridge.rolesShortcuts",
            listOf(
                "rolesList", "roleRequest", "appShortcuts",
                "shortcutLaunch", "shortcutPin",
            ),
        ),
        Feature(
            "bridge.intentTyped",
            listOf("intentTyped"),
        ),
        // T8 data surface: scoped callers see a feature only when
        // they can call one of its tools; state reflects private
        // enrolment without naming roots or consents.
        Feature(
            "data.projections",
            listOf("dataProjection"),
            bridge = "dataProjections",
        ),
        Feature(
            "data.fileIndex",
            listOf("fileIndexStatus", "fileIndexRebuild", "searchQuery", "searchRead"),
            bridge = "dataFileIndex",
        ),
        Feature(
            "data.sensorTriggers",
            listOf("sensorTriggerStatus"),
            bridge = "dataSensorTriggers",
        ),
        // T9 playbooks + app state machines: definitions on shared
        // storage, activation owner-pinned; scoped callers see the
        // feature only when they can call one of its tools.
        Feature(
            "playbooks",
            listOf(
                "playbooksList", "playbookRead", "playbookValidate",
                "playbookSave", "playbookDelete", "playbookActivate",
                "playbookRun", "playbookRuns", "playbookRollback",
            ),
            listOf("sharedStorage"),
        ),
        // T10 lifecycle: self-healing health, update awareness,
        // NAS backup, config sync, token lifecycle. Scoped callers
        // see the feature only when they can call one of its tools;
        // administration stays owner-only and phone-configured.
        Feature(
            "lifecycle",
            listOf(
                "lifecycleStatus", "updateCheck", "packagesWatch",
                "nasBackupRun", "configSyncStatus",
                "configSyncPublish", "configSyncApply",
                "tokenLifecycle", "listenerHeal",
            ),
        ),
        Feature(
            "appStateMachines",
            listOf(
                "appStateMachinesList", "appStateMachineRead",
                "appStateMachineValidate", "appStateMachineSave",
                "appStateMachineDelete", "appStateMachineActivate",
                "appStateMachineStatus", "appStateMachineAdvance",
            ),
            listOf("sharedStorage"),
        ),
    )

    val DEFINITION = DikcizNativeCommands.Definition(
        TYPE, "dikciz_capabilities",
        "Discover what this build can do, what is blocked and by what, and what the caller may use: " +
            "build identity, caller grants, feature registry with state/blockedBy/tools, and (owner only) " +
            "transports, device access, bridges, limits and audit chain head. Scoped callers receive a " +
            "fail-closed allowlisted view: only their own caller block, features whose tools they can call, " +
            "and blockers for those features. Explicit command.capabilities grant only; not a base tool.",
        emptyMap(),
    )

    fun execute(context: Context, actor: DikcizActor?): JSONObject {
        val effective = actor?.effective
        val owner = effective?.isOwner == true
        val access = effective?.access
        val deviceAccess = DikcizDeviceAccess.entries(context)
            .associate { it.requirement.persistedValue to it.state.persistedValue }
        val callable = { type: String ->
            effective != null && DikcizActorPipeline.allowsCommand(effective, type, null)
        }
        val features = JSONArray()
        for (feature in FEATURES) {
            val callableTools = feature.tools.filter(callable)
            if (!owner && callableTools.isEmpty()) continue
            val blockedBy = feature.requirements.filter { requirement ->
                deviceAccess[requirement] !in setOf("granted", "onDemand")
            }
            val state = when {
                feature.bridge in setOf(
                    "shizukuGate", "accessibilityGate",
                    "notificationGate",
                ) -> {
                    // T7 gates: available only when the phone-only
                    // second gate is on and Android access is
                    // granted; disabled is the default state.
                    DikcizPrivileged.attach(context)
                    val gate = when (feature.bridge) {
                        "shizukuGate" ->
                            DikcizPrivileged.state().shizuku
                        "accessibilityGate" ->
                            DikcizPrivileged.state().accessibility
                        else -> DikcizPrivileged.state().notification
                    }
                    when {
                        DikcizPrivileged.isCorrupt() -> "blocked"
                        !gate.enabled -> "disabled"
                        blockedBy.isNotEmpty() -> "blocked"
                        feature.bridge == "shizukuGate" &&
                            DikcizShizukuClient.status(context).state !=
                            DikcizShizukuClient.STATE_READY -> "blocked"
                        else -> "available"
                    }
                }
                feature.bridge in setOf(
                    "dataProjections", "dataFileIndex",
                    "dataSensorTriggers",
                ) -> {
                    DikcizDataSurface.attach(context)
                    when {
                        DikcizDataSurface.isCorrupt() -> "blocked"
                        feature.bridge == "dataFileIndex" &&
                            !DikcizDataSurface.state()
                                .fileIndex.enabled -> "disabled"
                        feature.bridge == "dataSensorTriggers" &&
                            DikcizDataSurface.state()
                                .sensorTriggers.none { it.enabled } ->
                            "disabled"
                        else -> "available"
                    }
                }
                feature.bridge != null -> {
                    DikcizBridges.attach(context)
                    when {
                        DikcizBridges.isCorrupt() -> "blocked"
                        DikcizBridges.state()
                            .bridge(feature.bridge).enabled -> "available"
                        else -> "disabled"
                    }
                }
                blockedBy.isNotEmpty() -> "blocked"
                else -> "available"
            }
            features.put(
                JSONObject().put("id", feature.id).put("state", state)
                    .put("blockedBy", JSONArray(blockedBy))
                    .put(
                        "tools",
                        JSONArray(
                            (if (owner) feature.tools else callableTools)
                                .mapNotNull { DikcizMcpControlPlane.toolNameForCommand(it) }
                                .sorted(),
                        ),
                    ),
            )
        }
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val build = JSONObject()
            .put("package", context.packageName)
            .put("version", packageInfo?.versionName ?: JSONObject.NULL)
            .put("safeMode", DikcizRuntimeState.safeMode ?: JSONObject.NULL)
        if (owner) {
            build.put("versionCode", packageInfo?.longVersionCode ?: JSONObject.NULL)
                .put("instanceId", DikcizRuntimeState.instanceId ?: JSONObject.NULL)
        }
        val caller = JSONObject()
            .put("actor", effective?.label ?: JSONObject.NULL)
            .put("actorKind", effective?.kind?.label ?: JSONObject.NULL)
            .put("owner", owner)
        // T10 §12.5: nudge, not enforcement — an owner credential
        // used over the network can do everything, including mint
        // owner tokens; a scoped token bounds the blast radius.
        if (owner && effective?.kind == DikcizActorKind.OwnerToken) {
            caller.put(
                "hint",
                "You are using the owner credential over the " +
                    "network. Consider minting a scoped token " +
                    "(remoteTokens create with only the grants this " +
                    "client needs), verifying capabilities as that " +
                    "token, then stopping remote owner-password use. " +
                    "See the token-lifecycle guide.",
            )
        }
        if (access != null) {
            caller.put("grants", JSONArray(access.permissions.sorted()))
            if (!owner) {
                caller.put("expiresAt", access.rules.expiresAt)
                    .put("requestsPerMinute", access.rules.requestsPerMinute)
            }
        } else if (effective != null &&
            effective.kind in setOf(DikcizActorKind.Script, DikcizActorKind.Rule)
        ) {
            caller.put("grants", JSONArray(effective.scriptGrants.sorted()))
        }
        val result = JSONObject()
            .put("build", build)
            .put("caller", caller)
            .put("features", features)
            .put(
                "keepAwakeLeases",
                DikcizPresence.leasesDocument(if (owner) null else effective?.label ?: ""),
            )
        if (!owner) return result
        // Owner-only allowlist below this line.
        result.put("transports", DikcizRuntimeState.transports ?: JSONObject.NULL)
        result.put("deviceAccess", DikcizDeviceAccess.document(context))
        DikcizBridges.attach(context)
        DikcizPrivileged.attach(context)
        val bridgeState = DikcizBridges.state()
        fun bridgeBlock(name: String): JSONObject {
            val bridge = bridgeState.bridge(name)
            return JSONObject()
                .put(
                    "state",
                    when {
                        DikcizBridges.isCorrupt() -> "corrupt"
                        bridge.enabled -> "enabled"
                        else -> "disabled"
                    },
                )
                .put("epoch", bridge.epoch)
        }
        result.put(
            "bridges",
            JSONObject()
                .put(
                    "shizuku",
                    JSONObject()
                        .put(
                            "state",
                            DikcizShizukuClient.status(context).state,
                        )
                        .put(
                            "epoch",
                            DikcizPrivileged.state().shizuku.epoch,
                        )
                        .put(
                            "enrolmentCount",
                            DikcizPrivileged.state().enrolments.size,
                        ),
                )
                .put("termux", bridgeBlock(DikcizBridges.BRIDGE_TERMUX))
                .put(
                    "tasker",
                    bridgeBlock(DikcizBridges.BRIDGE_TASKER)
                        .put(
                            "inboundEnabled",
                            bridgeState.taskerInboundEnabled,
                        )
                        .put(
                            "allowedTaskCount",
                            bridgeState.taskerTasks.size,
                        ),
                )
                .put("muse", bridgeBlock(DikcizBridges.BRIDGE_MUSE))
                .put(
                    "share",
                    bridgeBlock(DikcizBridges.BRIDGE_SHARE)
                        .put(
                            "destinationCount",
                            bridgeState.shareDestinations.size,
                        ),
                )
                .put(
                    "accessibility",
                    JSONObject()
                        .put(
                            "state",
                            deviceAccess["accessibility"] ?: "unavailable",
                        )
                        .put(
                            "gateEnabled",
                            DikcizPrivileged.state().accessibility.enabled,
                        )
                        .put(
                            "epoch",
                            DikcizPrivileged.state().accessibility.epoch,
                        ),
                )
                .put(
                    "notificationListener",
                    JSONObject()
                        .put(
                            "state",
                            deviceAccess["notificationListener"]
                                ?: "unavailable",
                        )
                        .put(
                            "gateEnabled",
                            DikcizPrivileged.state().notification.enabled,
                        )
                        .put(
                            "epoch",
                            DikcizPrivileged.state().notification.epoch,
                        )
                        .put(
                            "policyEpoch",
                            DikcizPrivileged.notificationPolicy()
                                .policyEpoch,
                        ),
                ),
        )
        val retention = DikcizAudit.retention()
        result.put(
            "limits",
            JSONObject()
                .put(
                    "audit",
                    JSONObject().put("retentionDays", retention.retentionDays)
                        .put("maximumRecords", retention.maximumRecords)
                        .put("digestEpoch", DikcizAudit.digestEpoch())
                        .put("keyStorage", DikcizAudit.keyStorage()),
                )
                .put(
                    "undo",
                    JSONObject()
                        .put("maximumEntries", DikcizUndoJournal.MAXIMUM_ENTRIES)
                        .put("maximumPreimageBytes", DikcizUndoJournal.MAXIMUM_PREIMAGE_BYTES)
                        .put("maximumTotalBytes", DikcizUndoJournal.MAXIMUM_TOTAL_BYTES)
                        .put("retentionMilliseconds", DikcizUndoJournal.RETENTION_MILLISECONDS),
                )
                .put(
                    "stateSnapshots",
                    JSONObject()
                        .put("maximumSnapshots", DikcizStateSnapshot.MAXIMUM_SNAPSHOTS)
                        .put("maximumBytes", DikcizStateSnapshot.MAXIMUM_SNAPSHOT_BYTES)
                        .put("retentionMilliseconds", DikcizStateSnapshot.RETENTION_MILLISECONDS),
                )
                .put(
                    "diff",
                    JSONObject()
                        .put("maximumChanges", DikcizJsonDiff.MAXIMUM_CHANGES)
                        .put("maximumDiffBytes", DikcizJsonDiff.MAXIMUM_DIFF_BYTES)
                        .put(
                            "maximumClientDocumentBytes",
                            DikcizJsonDiff.MAXIMUM_CLIENT_DOCUMENT_BYTES,
                        ),
                ),
        )
        result.put(
            "audit",
            JSONObject()
                .put("available", DikcizAudit.available())
                .put("chainHead", DikcizAudit.chainHead())
                .put("checkpoint", DikcizAudit.checkpoint() ?: JSONObject.NULL)
                .put("unauthenticated", DikcizAudit.unauthenticatedCounters()),
        )
        result.put("policy", DikcizPolicy.capabilitiesJson())
        // T10 health: watchdog/listener state for the owner;
        // scoped callers use lifecycleStatus under its grant.
        DikcizLifecycle.attach(context)
        result.put(
            "health",
            DikcizLifecycleHealth.document(owner = true)
                .put(
                    "lifecycleConfigured",
                    JSONObject()
                        .put(
                            "updateSource",
                            DikcizLifecycle.state()
                                .updateSource.configured,
                        )
                        .put(
                            "backupTarget",
                            DikcizLifecycle.state()
                                .backupTarget.configured,
                        )
                        .put(
                            "backupScheduleEnabled",
                            DikcizLifecycle.state()
                                .backupSchedule.enabled,
                        )
                        .put(
                            "heartbeatEnabled",
                            DikcizLifecycle.state().heartbeat.enabled,
                        )
                        .put(
                            "corrupt",
                            DikcizLifecycle.isCorrupt(),
                        ),
                ),
        )
        DikcizUndo.recoveryNotice?.let { result.put("undoRecoveryNotice", it) }
        return result
    }
}
