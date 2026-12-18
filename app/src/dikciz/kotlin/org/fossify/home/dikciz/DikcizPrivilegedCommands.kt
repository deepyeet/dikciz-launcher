package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Privileged surface commands (design §8, R4/R9; tranche T7).
 * Administration (privilegedGet/Update) is owner-only: gate
 * enablement, dormant-holder reaffirmation and reset are
 * phone-only owner-UI acts; the notification policy is sensitive
 * admin. Accessibility gestures/global actions and the
 * notification/media surfaces execute in
 * [DikcizPrivilegedExecution].
 */
internal object DikcizPrivilegedCommands {
    private fun text(maximum: Int, description: String? = null): JSONObject =
        JSONObject().put("type", "string").put("maxLength", maximum)
            .apply { description?.let { put("description", it) } }

    private fun enumeration(vararg values: String): JSONObject =
        text(64).put("enum", JSONArray(values.toList()))

    private fun bool(): JSONObject = JSONObject().put("type", "boolean")

    private fun integer(minimum: Int, maximum: Int): JSONObject =
        JSONObject().put("type", "integer").put("minimum", minimum)
            .put("maximum", maximum)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_GET, "dikciz_privileged_get",
            "Read privileged surface state: accessibility/notification gates and epochs, " +
                "dormant-holder suspension, and the per-app notification policy with migration proposals. " +
                "Owner-only and non-delegable: explicit command.privilegedGet grants are inert. " +
                "Works in safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_UPDATE, "dikciz_privileged_update",
            "Update privileged surface state. Owner-only. Gate enablement, " +
                "dormant-holder reaffirmation and reset are phone-only enrolment acts " +
                "refused for owner tokens and jobs; notification policy is sensitive admin " +
                "(owner token allowed). patch fields: reset, " +
                "accessibility{enabled}, notification{enabled}, notificationPolicy{defaultMode," +
                "apps,replyAllowedApps,actionAllowedApps,mediaAllowedApps," +
                "importantWidgetAddresses}, reaffirmHolders (feature:holder ids). " +
                "Optional expectedRevision CAS from privilegedGet. " +
                "Enabling a gate bumps its dormant-grant epoch: pre-existing scoped/script " +
                "holders are suspended until reaffirmed on the phone.",
            mapOf(
                "patch" to JSONObject().put("type", "object"),
                "expectedRevision" to text(80),
                "fieldClass" to text(16, "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only."),
            ),
            setOf("patch"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_ACCESSIBILITY_GESTURE,
            "dikciz_accessibility_gesture",
            "Perform one accessibility gesture (tap, hold, doubleTap, swipe, twoFingerSwipe) " +
                "against an unexpired accessibility snapshot. Explicit per-gesture selector " +
                "grant only; ui.control does not include gestures. Requires the owner to have " +
                "enabled Frecency in Android Accessibility settings and the phone-only second " +
                "gate in Privileged settings; presence-gated like other input injection.",
            mapOf(
                "snapshotId" to text(128),
                "gesture" to enumeration(
                    "tap", "hold", "doubleTap", "swipe", "twoFingerSwipe",
                ),
                "x" to integer(0, 100000),
                "y" to integer(0, 100000),
                "startX" to integer(0, 100000),
                "startY" to integer(0, 100000),
                "endX" to integer(0, 100000),
                "endY" to integer(0, 100000),
                "secondStartX" to integer(0, 100000),
                "secondStartY" to integer(0, 100000),
                "secondEndX" to integer(0, 100000),
                "secondEndY" to integer(0, 100000),
                "durationMilliseconds" to integer(1, 10000),
                "humanize" to bool(),
                "targetWidth" to integer(1, 100000),
                "targetHeight" to integer(1, 100000),
            ),
            setOf("snapshotId", "gesture"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_ACCESSIBILITY_GLOBAL,
            "dikciz_accessibility_global_action",
            "Perform one accessibility global action (back, home, recents, notifications, " +
                "quickSettings, lockScreen, takeScreenshot). Explicit per-action selector grant " +
                "only; lockScreen and takeScreenshot are never in any bundle, and ui.control " +
                "does not include global actions. takeScreenshot triggers the system screenshot " +
                "only; no image is returned. Requires Android accessibility enable plus the " +
                "phone-only second gate; presence-gated.",
            mapOf(
                "action" to enumeration(
                    "back", "home", "recents", "notifications",
                    "quickSettings", "lockScreen", "takeScreenshot",
                ),
            ),
            setOf("action"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT,
            "dikciz_notifications_important",
            "Narrow important-notifications projection: policy-filtered (metadata-only by " +
                "default, full only for owner-opted apps, hidden apps excluded), no action " +
                "tokens. Placed widgets may call it only when their widget address is " +
                "owner-enrolled in Privileged settings; other actors need the explicit " +
                "command.notificationsImportant grant. Requires the phone-only notification " +
                "gate.",
            mapOf("limit" to integer(1, 50)),
            readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_MEDIA_CONTROL, "dikciz_media_control",
            "Control one media session (play, pause, playPause, skipNext, skipPrevious, " +
                "seekTo) for a media-allowed app. Explicit per-command selector grant only; " +
                "media.read does not include control. Requires Android listener access, the " +
                "phone-only notification gate and the app in mediaAllowedApps.",
            mapOf(
                "packageName" to text(255),
                "command" to enumeration(
                    "play", "pause", "playPause", "skipNext",
                    "skipPrevious", "seekTo",
                ),
                "positionMilliseconds" to integer(0, 86400000),
            ),
            setOf("packageName", "command"), readOnly = false,
        ),
    )

    fun validate(type: String, request: JSONObject) {
        fun invalid(message: String): Nothing =
            DikcizNativeCommands.invalid(message)
        when (type) {
            DikcizPrivileged.TYPE_UPDATE -> {
                val patch = request.optJSONObject("patch")
                    ?: invalid("patch must be an object")
                val allowed = setOf(
                    "reset", "accessibility", "notification",
                    "notificationPolicy", "reaffirmHolders",
                )
                if (patch.keys().asSequence().any { it !in allowed }) {
                    invalid("unknown privileged patch field")
                }
                if (patch.length() == 0) invalid("patch is empty")
            }
            DikcizPrivileged.TYPE_MEDIA_CONTROL -> {
                if (!DikcizBridges.isPackageName(
                        request.getString("packageName"),
                    )
                ) {
                    invalid("packageName is invalid")
                }
                val seek = request.getString("command") == "seekTo"
                if (seek != request.has("positionMilliseconds")) {
                    invalid(
                        "positionMilliseconds is required for " +
                            "seekTo and refused otherwise",
                    )
                }
            }
            DikcizPrivileged.TYPE_ACCESSIBILITY_GESTURE -> {
                val kind = DikcizAccessibilityGestureKind
                    .fromPersistedValue(request.getString("gesture"))
                    ?: invalid("unknown gesture")
                val allowed = setOf("snapshotId", "gesture") +
                    kind.fields + kind.optionalFields
                if (request.keys().asSequence().any { it !in allowed } ||
                    kind.fields.any { !request.has(it) }
                ) {
                    invalid("gesture fields do not match the gesture kind")
                }
            }
        }
    }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.attach(context)
        return when (type) {
            DikcizPrivileged.TYPE_GET -> privilegedGet(context)
            DikcizPrivileged.TYPE_UPDATE ->
                privilegedUpdate(context, request, actor)
            else -> DikcizPrivilegedExecution.execute(
                context, type, request, actor,
            )
        }
    }

    // ---- holders ----------------------------------------------------

    internal val FEATURE_COMMANDS = mapOf(
        DikcizPrivileged.FEATURE_ACCESSIBILITY to setOf(
            "accessibilitySnapshot", "accessibilityAction",
            "displayScreenshot",
            DikcizPrivileged.TYPE_ACCESSIBILITY_GESTURE,
            DikcizPrivileged.TYPE_ACCESSIBILITY_GLOBAL,
        ),
        DikcizPrivileged.FEATURE_NOTIFICATION to setOf(
            "notificationsList", "notificationManage",
            "mediaSessionsList",
            DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT,
            DikcizPrivileged.TYPE_MEDIA_CONTROL,
        ),
    )

    private val FEATURE_BUNDLES = mapOf(
        DikcizPrivileged.FEATURE_ACCESSIBILITY to setOf(
            DikcizRemotePolicy.UI_CONTROL,
            DikcizRemotePolicy.PERMISSION_UI_READ,
            DikcizRemotePolicy.PERMISSION_SCREEN_CAPTURE,
        ),
        DikcizPrivileged.FEATURE_NOTIFICATION to setOf(
            DikcizRemotePolicy.PERMISSION_NOTIFICATIONS_READ,
            DikcizRemotePolicy.PERMISSION_NOTIFICATIONS_CONTROL,
            DikcizRemotePolicy.PERMISSION_MEDIA_READ,
        ),
    )

    internal val FEATURE_SCRIPT_GRANTS = mapOf(
        DikcizPrivileged.FEATURE_ACCESSIBILITY to setOf(
            "commandUiControl", "commandAccessibilityGesture",
            "commandAccessibilityGlobal", "accessibilityAction",
            "accessibilityGesture", "accessibilityGlobalAction",
        ),
        DikcizPrivileged.FEATURE_NOTIFICATION to setOf(
            "commandDataRead.notifications",
            "commandDataWrite.notifications",
            "commandDataRead.notificationsImportant",
            // Media read enumerates like media write: a script
            // holding only commandDataRead.media is suspended by
            // the notification epoch and must appear for owner
            // reaffirmation.
            "commandDataRead.media",
            "commandDataWrite.media",
            "notificationControl", "mediaControl",
        ),
    )

    /**
     * Holders suspended by one feature's dormant epoch: scoped
     * tokens created before enablement holding a relevant grant,
     * and script/rule holders named in the config document. Best
     * effort enumeration for owner review; the handler gate is
     * authoritative per call.
     */
    internal fun suspendedHolders(
        context: Context,
        feature: String,
        state: DikcizPrivileged.State,
    ): List<String> {
        val gate = state.gate(feature)
        if (!gate.enabled) return emptyList()
        val commands = FEATURE_COMMANDS.getValue(feature)
        val grants = DikcizRemoteCapabilities.entries
            .filter { it.command in commands }.map { it.id }.toSet() +
            FEATURE_BUNDLES.getValue(feature)
        val suspended = sortedSetOf<String>()
        DikcizRemoteAccessAuth.holdersOf(context, grants)
            .forEach { holder ->
                val id = "token:" + holder.id
                if (holder.createdAt < gate.epoch &&
                    id !in gate.reaffirmedHolders
                ) {
                    suspended += id
                }
            }
        val buckets = FEATURE_SCRIPT_GRANTS.getValue(feature)
        runCatching {
            val configuration = HomeConfigStore(context).loadOrCreate()
            for (automationScript in configuration.automation.scripts) {
                if (!automationScript.enabled) continue
                val script = configuration.scripts.firstOrNull {
                    it.id == automationScript.scriptID
                } ?: continue
                if (!script.enabled) continue
                val policy = configuration.automation
                    .policy(automationScript.policyID) ?: continue
                if (!policy.enabled) continue
                val scriptGrants = policy.actions
                    .map { it.persistedValue }.toSet()
                if (buckets.none { it in scriptGrants }) continue
                val holder = "script:" + script.id
                val legacy = "rule:" + script.id
                if (holder !in gate.reaffirmedHolders &&
                    legacy !in gate.reaffirmedHolders
                ) {
                    suspended += holder
                }
            }
        }
        return suspended.toList()
    }

    // ---- get ----------------------------------------------------------

    private fun gateJson(
        context: Context,
        feature: String,
        state: DikcizPrivileged.State,
    ): JSONObject {
        val gate = state.gate(feature)
        return JSONObject()
            .put("enabled", gate.enabled)
            .put("epoch", gate.epoch)
            .put(
                "reaffirmedHolders",
                JSONArray(gate.reaffirmedHolders.sorted()),
            )
            .put(
                "suspendedHolders",
                JSONArray(suspendedHolders(context, feature, state)),
            )
    }

    internal fun privilegedGet(context: Context): JSONObject {
        val state = DikcizPrivileged.state()
        val policy = state.notificationPolicy
        // Migration proposals (R9): automation-policy package lists
        // are proposed for the private policy, never auto-applied;
        // reply/full migrate empty by construction.
        val proposedAction = sortedSetOf<String>()
        val proposedMedia = sortedSetOf<String>()
        runCatching {
            val configuration = HomeConfigStore(context).loadOrCreate()
            for (policyEntry in configuration.automation.policies) {
                proposedAction += policyEntry.notificationActionPackages
                proposedMedia += policyEntry.mediaSessionPackages
            }
        }
        proposedAction -= policy.actionAllowedApps
        proposedMedia -= policy.mediaAllowedApps
        return JSONObject()
            .put("revision", DikcizPrivileged.revision(state))
            .put("corrupt", DikcizPrivileged.isCorrupt())
            .put(
                "corruptReason",
                DikcizPrivileged.corruptReason() ?: JSONObject.NULL,
            )
            .put(
                "accessibility",
                gateJson(
                    context, DikcizPrivileged.FEATURE_ACCESSIBILITY,
                    state,
                ).put(
                    "androidEnabled",
                    DikcizAccessibilityAutomation.isEnabled(context),
                ),
            )
            .put(
                "notification",
                gateJson(
                    context, DikcizPrivileged.FEATURE_NOTIFICATION,
                    state,
                ).put(
                    "androidListenerAccess",
                    DikcizAutomationStatus
                        .hasNotificationListenerAccess(context),
                ).put(
                    "policy",
                    JSONObject()
                        .put("defaultMode", policy.defaultMode)
                        .put("apps", JSONObject(policy.apps))
                        .put(
                            "replyAllowedApps",
                            JSONArray(policy.replyAllowedApps.sorted()),
                        )
                        .put(
                            "actionAllowedApps",
                            JSONArray(policy.actionAllowedApps.sorted()),
                        )
                        .put(
                            "mediaAllowedApps",
                            JSONArray(policy.mediaAllowedApps.sorted()),
                        )
                        .put(
                            "importantWidgetAddresses",
                            JSONArray(
                                policy.importantWidgetAddresses.sorted(),
                            ),
                        )
                        .put("policyEpoch", policy.policyEpoch),
                ).put(
                    "proposedActionAllowedApps",
                    JSONArray(proposedAction.toList()),
                ).put(
                    "proposedMediaAllowedApps",
                    JSONArray(proposedMedia.toList()),
                ),
            )
    }

    // ---- update ---------------------------------------------------------

    private fun requirePhoneOnly(actor: DikcizActor?, what: String) {
        if (actor?.kind != DikcizActorKind.OwnerUi) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "$what is phone-only (owner UI); owner tokens and " +
                    "jobs cannot do it",
            )
        }
    }

    internal fun isHolderId(holder: String): Boolean =
        DikcizBridgeCommands.isHolderId(holder)

    private fun privilegedUpdate(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Gate/reaffirm/reset mutations are phone-only;
        // notification policy is sensitive admin (owner token).
        // Checked before
        // and inside the update lock against the state actually
        // being mutated. Direct execute bypasses dispatch, so the
        // handler re-derives the field class itself.
        val derived = DikcizSettingsPolicy.classify(
            DikcizPrivileged.TYPE_UPDATE, request,
        )
        if (derived == DikcizSettingsPolicy.FieldClass.Unknown) {
            DikcizNativeCommands.invalid("patch has unknown fields")
        }
        DikcizSettingsPolicy.fieldClassClaimError(
            DikcizPrivileged.TYPE_UPDATE, request, derived,
        )?.let { DikcizNativeCommands.invalid(it) }
        if (actor?.effective?.isOwner != true) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "privileged administration is owner-only",
            )
        }
        if (derived == DikcizSettingsPolicy.FieldClass.Enrolment) {
            requirePhoneOnly(actor, "Privileged gate change")
        }
        val patch = request.getJSONObject("patch")
        val expectedRevision =
            request.optString("expectedRevision").ifEmpty { null }
        if (patch.optBoolean("reset", false)) {
            DikcizPrivileged.update(force = true) {
                DikcizPrivileged.State()
            }
            DikcizNotificationActionRegistry.clear()
            // Reset closes every gate: accessibility demand drops
            // to idle with it.
            DikcizAccessibilityDemandCoordinator.syncAsync(context)
            return privilegedGet(context).put("reset", true)
        }
        if (DikcizPrivileged.isCorrupt()) {
            throw DikcizAutomationRequestException(
                DikcizPrivileged.ERROR_CORRUPT,
                "Privileged state is corrupt; reset it from the " +
                    "phone first",
            )
        }
        var notificationChanged = false
        val next = DikcizPrivileged.update { state ->
            if (derived == DikcizSettingsPolicy.FieldClass.Enrolment) {
                requirePhoneOnly(actor, "Privileged gate change")
            }
            if (DikcizPrivileged.isCorrupt()) {
                throw DikcizAutomationRequestException(
                    DikcizPrivileged.ERROR_CORRUPT,
                    "Privileged state is corrupt; reset it from " +
                        "the phone first",
                )
            }
            if (expectedRevision != null &&
                expectedRevision != DikcizPrivileged.revision(state)
            ) {
                throw DikcizAutomationRequestException(
                    DikcizPrivileged.ERROR_CONFLICT,
                    "Privileged revision changed; re-read with " +
                        "privilegedGet",
                )
            }
            var updated = state
            val now = System.currentTimeMillis()
            for (feature in DikcizPrivileged.FEATURES) {
                val section = patch.optJSONObject(feature) ?: continue
                if (!section.has("enabled")) continue
                val enabled = section.optBoolean("enabled")
                val gate = updated.gate(feature)
                if (enabled == gate.enabled) continue
                updated = updated.withGate(
                    feature,
                    if (enabled) {
                        // Enabling bumps the dormant epoch and
                        // clears reaffirmations (R4).
                        DikcizPrivileged.GateState(
                            enabled = true, epoch = now,
                            reaffirmedHolders = emptySet(),
                        )
                    } else {
                        gate.copy(enabled = false)
                    },
                )
                if (feature == DikcizPrivileged.FEATURE_NOTIFICATION) {
                    notificationChanged = true
                }
            }
            patch.optJSONObject("notificationPolicy")?.let { section ->
                val current = updated.notificationPolicy
                fun packages(key: String, fallback: Set<String>) =
                    if (section.has(key)) {
                        DikcizBridges.stringList(
                            section, key,
                            DikcizPrivileged.MAXIMUM_POLICY_APPS, 255,
                        ).toSet()
                    } else {
                        fallback
                    }
                val policy = DikcizPrivileged.NotificationPolicy(
                    defaultMode = section.optString(
                        "defaultMode", current.defaultMode,
                    ),
                    apps = if (section.has("apps")) {
                        DikcizBridges.stringMap(
                            section.optJSONObject("apps"),
                            DikcizPrivileged.MAXIMUM_POLICY_APPS, 16,
                        )
                    } else {
                        current.apps
                    },
                    replyAllowedApps = packages(
                        "replyAllowedApps", current.replyAllowedApps,
                    ),
                    actionAllowedApps = packages(
                        "actionAllowedApps", current.actionAllowedApps,
                    ),
                    mediaAllowedApps = packages(
                        "mediaAllowedApps", current.mediaAllowedApps,
                    ),
                    importantWidgetAddresses = if (
                        section.has("importantWidgetAddresses")
                    ) {
                        DikcizBridges.stringList(
                            section, "importantWidgetAddresses",
                            64, 160,
                        ).toSet()
                    } else {
                        current.importantWidgetAddresses
                    },
                    policyEpoch = current.policyEpoch,
                )
                DikcizPrivileged.validateNotificationPolicy(policy)
                    ?.let { error ->
                        throw DikcizAutomationRequestException(
                            "validation_failed", error,
                        )
                    }
                if (policy != current) {
                    // Every policy change bumps the epoch, which
                    // burns outstanding action tokens at redeem.
                    updated = updated.copy(
                        notificationPolicy = policy.copy(
                            policyEpoch = current.policyEpoch + 1,
                        ),
                    )
                    notificationChanged = true
                }
            }
            patch.optJSONArray("reaffirmHolders")?.let { reaffirm ->
                for (index in 0 until reaffirm.length()) {
                    val entry = reaffirm.optString(index)
                    val feature = entry.substringBefore(':', "")
                    val holder = entry.substringAfter(':', "")
                    if (feature !in DikcizPrivileged.FEATURES ||
                        !isHolderId(holder)
                    ) {
                        throw DikcizAutomationRequestException(
                            "validation_failed",
                            "reaffirmHolders entries are " +
                                "feature:(token|script|rule):id",
                        )
                    }
                    val gate = updated.gate(feature)
                    val reaffirmed = gate.reaffirmedHolders + holder
                    if (reaffirmed.size >
                        DikcizPrivileged.MAXIMUM_REAFFIRMED
                    ) {
                        throw DikcizAutomationRequestException(
                            "validation_failed",
                            "too many reaffirmed holders",
                        )
                    }
                    updated = updated.withGate(
                        feature,
                        gate.copy(reaffirmedHolders = reaffirmed),
                    )
                }
            }
            updated
        }
        if (notificationChanged) {
            DikcizNotificationActionRegistry.clear()
        }
        // Gate toggle / reaffirmation changes which accessibility
        // consumers are deliverable; re-resolve demand. The event
        // path rechecks the gate at publish time, so the async
        // disarm cannot leak events meanwhile.
        DikcizAccessibilityDemandCoordinator.syncAsync(context)
        return privilegedGet(context)
            .put("revision", DikcizPrivileged.revision(next))
    }
}
