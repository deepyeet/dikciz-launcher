package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Privileged bridge commands (design §8, R4/R8/R9; tranche T7).
 * Administration (privilegedGet/Update) is owner-only and every
 * mutation is a phone-only owner-UI act: enablement, enrolment,
 * root-server opt-in, caps, notification policy, confirmation
 * approval and dormant-holder reaffirmation cannot be done by an
 * owner token, job or script. The Shizuku facade is allowlisted
 * only — no generic shell — with dimensional target enrolment,
 * destructive caps, per-call phone confirmation and CAS undo.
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
            "Read privileged bridge state: Shizuku/accessibility/notification gates and epochs, " +
                "dormant-holder suspension, target enrolments, destructive caps and usage, pending " +
                "phone confirmations, and the per-app notification policy with migration proposals. " +
                "Owner-only and non-delegable: explicit command.privilegedGet grants are inert. " +
                "Works in safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_UPDATE, "dikciz_privileged_update",
            "Update privileged bridge state. Owner-only. Gate enablement, target enrolment, root-server opt-in, " +
                "confirmation approval, dormant-holder reaffirmation and reset are phone-only enrolment acts " +
                "refused for owner tokens and jobs; caps and notification policy are sensitive admin " +
                "(owner token allowed). patch fields: reset, shizuku{enabled}, " +
                "rootServerAllowed, enrolments[{packageName,operationClass,subTarget}], " +
                "caps{clearDataPerDay,disablePerDay,permissionGrantPerDay,writesPerHour}, " +
                "accessibility{enabled}, notification{enabled}, notificationPolicy{defaultMode," +
                "apps,replyAllowedApps,actionAllowedApps,mediaAllowedApps," +
                "importantWidgetAddresses}, reaffirmHolders (feature:holder ids), " +
                "confirmations{approve,deny}. Optional expectedRevision CAS from privilegedGet. " +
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
            DikcizPrivileged.TYPE_SHIZUKU_STATUS, "dikciz_shizuku_status",
            "Read Shizuku bridge status: not_installed, not_running, permission_required, ready, " +
                "disabled_by_owner, version_unsupported or root_server_refused, with server " +
                "uid/mode for owner and privileged.read holders. Shizuku is never auto-started; " +
                "not running after a reboot is normal. Needs privileged.read or the explicit " +
                "command.shizukuStatus grant. Works in safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_STATE, "dikciz_privileged_state",
            "Read enrolled-target state through the Shizuku facade: package enabled state, " +
                "permission grant, app-op mode, role holders or an allowlisted setting value. " +
                "Reads are enrolment-gated per target (setting reads need no enrolment). Needs " +
                "privileged.read or an explicit command.privilegedState selector grant, and the " +
                "bridge owner-enabled on the phone. Works in safe mode.",
            mapOf(
                "kind" to enumeration(
                    "package", "permission", "appops", "role", "setting",
                ),
                "packageName" to text(255),
                "permission" to text(255),
                "op" to text(64),
                "role" to text(64),
                "settingId" to text(64),
            ),
            setOf("kind"), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_APP_STATE, "dikciz_privileged_app_state",
            "Disable, enable, force-stop or clear data of an enrolled package through the " +
                "allowlisted Shizuku facade (no generic shell). Explicit per-action selector " +
                "grant only; there is no privileged write bundle. clearData and disabling a " +
                "launcher/IME/telephony package need per-call phone confirmation; destructive " +
                "caps apply. Critical packages and Frecency itself are refused. disable/enable " +
                "are CAS-undoable; forceStop and clearData are not.",
            mapOf(
                "packageName" to text(255),
                "action" to enumeration(
                    "disable", "enable", "forceStop", "clearData",
                ),
            ),
            setOf("packageName", "action"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_PERMISSION, "dikciz_privileged_permission",
            "Grant or revoke one runtime permission the enrolled target declares, through the " +
                "allowlisted Shizuku facade. Enrolment is dimensional (package x permission). " +
                "Explicit per-action selector grant only. Grants need per-call phone " +
                "confirmation and count against the daily cap. CAS-undoable.",
            mapOf(
                "packageName" to text(255),
                "permission" to text(255),
                "action" to enumeration("grant", "revoke"),
            ),
            setOf("packageName", "permission", "action"),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_APPOPS, "dikciz_privileged_appops",
            "Set one allowlisted app-op mode (runInBackground, runAnyInBackground, wakeLock, " +
                "postNotification, pictureInPicture, startForeground) for an enrolled package " +
                "through the Shizuku facade. Explicit per-op selector grant only. CAS-undoable.",
            mapOf(
                "packageName" to text(255),
                "op" to enumeration(
                    "runInBackground", "runAnyInBackground", "wakeLock",
                    "postNotification", "pictureInPicture",
                    "startForeground",
                ),
                "mode" to text(16),
            ),
            setOf("packageName", "op", "mode"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_ROLE, "dikciz_privileged_role",
            "Assign an enrolled package as holder of an allowlisted role (home, sms, browser, " +
                "dialer, assistant) through the Shizuku facade, with holder read-back. Explicit " +
                "per-role selector grant only. The home role needs per-call phone confirmation. " +
                "CAS-undoable when a single previous holder can be restored.",
            mapOf(
                "role" to enumeration(
                    "home", "sms", "browser", "dialer", "assistant",
                ),
                "packageName" to text(255),
            ),
            setOf("role", "packageName"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizPrivileged.TYPE_SETTING, "dikciz_privileged_setting",
            "Write one enumerated setting through the Shizuku facade: " +
                "headsUpNotificationsEnabled and wifiScanAlwaysEnabled (boolean), " +
                "windowAnimationScale/transitionAnimationScale/animatorDurationScale (discrete " +
                "0..5 steps), stayOnWhilePluggedIn (bitmask 0..7), immersiveModeConfirmations " +
                "(confirmed|prompt). Explicit per-setting selector grant only. " +
                "Enabled-accessibility-services, enabled-notification-listeners, package " +
                "verifier and location mode are permanently excluded. CAS-undoable.",
            mapOf(
                "settingId" to enumeration(
                    "headsUpNotificationsEnabled", "windowAnimationScale",
                    "transitionAnimationScale", "animatorDurationScale",
                    "stayOnWhilePluggedIn", "wifiScanAlwaysEnabled",
                    "immersiveModeConfirmations",
                ),
                "value" to JSONObject()
                    .put("description", "Typed value for the settingId."),
            ),
            setOf("settingId", "value"), readOnly = false,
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
                    "reset", "shizuku", "rootServerAllowed", "enrolments",
                    "caps", "accessibility", "notification",
                    "notificationPolicy", "reaffirmHolders",
                    "confirmations",
                )
                if (patch.keys().asSequence().any { it !in allowed }) {
                    invalid("unknown privileged patch field")
                }
                if (patch.length() == 0) invalid("patch is empty")
            }
            DikcizPrivileged.TYPE_STATE -> {
                val kind = request.getString("kind")
                val required = when (kind) {
                    "package" -> setOf("packageName")
                    "permission" -> setOf("packageName", "permission")
                    "appops" -> setOf("packageName", "op")
                    "role" -> setOf("packageName", "role")
                    "setting" -> setOf("settingId")
                    else -> invalid("unknown kind")
                }
                val fields = setOf(
                    "packageName", "permission", "op", "role", "settingId",
                )
                if (required.any { request.optString(it).isBlank() } ||
                    fields.any { request.has(it) && it !in required }
                ) {
                    invalid("privilegedState fields do not match kind")
                }
                request.optString("packageName").takeIf { it.isNotEmpty() }
                    ?.let {
                        if (!DikcizBridges.isPackageName(it)) {
                            invalid("packageName is invalid")
                        }
                    }
                if (kind == "appops" &&
                    request.getString("op") !in
                    DikcizPrivilegedAllowlist.APPOPS
                ) {
                    invalid("op is not allowlisted")
                }
                if (kind == "role" &&
                    request.getString("role") !in
                    DikcizPrivilegedAllowlist.ROLES
                ) {
                    invalid("role is not allowlisted")
                }
                if (kind == "setting" &&
                    request.getString("settingId") !in
                    DikcizPrivilegedAllowlist.SETTINGS
                ) {
                    invalid("settingId is not allowlisted")
                }
                if (kind == "permission" &&
                    !DikcizPrivileged.isPermissionName(
                        request.getString("permission"),
                    )
                ) {
                    invalid("permission is invalid")
                }
            }
            DikcizPrivileged.TYPE_APP_STATE,
            DikcizPrivileged.TYPE_PERMISSION,
            DikcizPrivileged.TYPE_APPOPS,
            DikcizPrivileged.TYPE_ROLE,
            DikcizPrivileged.TYPE_MEDIA_CONTROL -> {
                if (!DikcizBridges.isPackageName(
                        request.getString("packageName"),
                    )
                ) {
                    invalid("packageName is invalid")
                }
                if (type == DikcizPrivileged.TYPE_PERMISSION &&
                    !DikcizPrivileged.isPermissionName(
                        request.getString("permission"),
                    )
                ) {
                    invalid("permission is invalid")
                }
                if (type == DikcizPrivileged.TYPE_APPOPS &&
                    request.getString("mode") !in
                    DikcizPrivilegedAllowlist.APPOP_MODES
                ) {
                    invalid("mode must be allow, ignore, deny or default")
                }
                if (type == DikcizPrivileged.TYPE_MEDIA_CONTROL) {
                    val seek = request.getString("command") == "seekTo"
                    if (seek != request.has("positionMilliseconds")) {
                        invalid(
                            "positionMilliseconds is required for " +
                                "seekTo and refused otherwise",
                        )
                    }
                }
            }
            DikcizPrivileged.TYPE_SETTING -> {
                val error = DikcizPrivilegedAllowlist
                    .validateSettingValue(
                        request.getString("settingId"),
                        request.opt("value"),
                    )
                if (error != null) invalid(error)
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
        DikcizPrivileged.FEATURE_SHIZUKU to setOf(
            DikcizPrivileged.TYPE_SHIZUKU_STATUS,
            DikcizPrivileged.TYPE_STATE,
            DikcizPrivileged.TYPE_APP_STATE,
            DikcizPrivileged.TYPE_PERMISSION,
            DikcizPrivileged.TYPE_APPOPS,
            DikcizPrivileged.TYPE_ROLE,
            DikcizPrivileged.TYPE_SETTING,
        ),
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
        DikcizPrivileged.FEATURE_SHIZUKU to
            setOf(DikcizRemotePolicy.PERMISSION_PRIVILEGED_READ),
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
        DikcizPrivileged.FEATURE_SHIZUKU to setOf("commandPrivileged"),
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
        val now = System.currentTimeMillis()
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
                "shizuku",
                gateJson(
                    context, DikcizPrivileged.FEATURE_SHIZUKU, state,
                ).put(
                    "status",
                    DikcizShizukuClient.status(context).toJson(),
                ).put("rootServerAllowed", state.rootServerAllowed),
            )
            .put(
                "enrolments",
                JSONArray(state.enrolments.map { it.toJson() }),
            )
            .put(
                "caps",
                JSONObject()
                    .put("clearDataPerDay", state.caps.clearDataPerDay)
                    .put("disablePerDay", state.caps.disablePerDay)
                    .put(
                        "permissionGrantPerDay",
                        state.caps.permissionGrantPerDay,
                    )
                    .put("writesPerHour", state.caps.writesPerHour),
            )
            .put(
                "usage",
                JSONObject()
                    .put("day", state.usage.day)
                    .put("clearData", state.usage.clearData)
                    .put("disable", state.usage.disable)
                    .put("permissionGrant", state.usage.permissionGrant)
                    .put("writesThisHour", state.usage.writes),
            )
            .put(
                "confirmations",
                JSONArray(state.confirmations.filter {
                    it.expiresAt > now && it.status != "claimed"
                }.map { entry ->
                    JSONObject().put("id", entry.id)
                        .put("summary", entry.summary)
                        .put("actor", entry.actorLabel)
                        .put("status", entry.status)
                        .put("expiresAt", entry.expiresAt)
                }),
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
        // Enrolment mutations are phone-only; caps/notification
        // policy are sensitive admin (owner token). Checked before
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
            requirePhoneOnly(actor, "Privileged enrolment")
        }
        val patch = request.getJSONObject("patch")
        val expectedRevision =
            request.optString("expectedRevision").ifEmpty { null }
        if (patch.optBoolean("reset", false)) {
            DikcizPrivileged.update(force = true) {
                DikcizPrivileged.State()
            }
            DikcizShizukuClient.unbind(context)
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
        var shizukuDisabled = false
        var notificationChanged = false
        val next = DikcizPrivileged.update { state ->
            if (derived == DikcizSettingsPolicy.FieldClass.Enrolment) {
                requirePhoneOnly(actor, "Privileged enrolment")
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
                if (feature == DikcizPrivileged.FEATURE_SHIZUKU &&
                    !enabled
                ) {
                    shizukuDisabled = true
                }
                if (feature == DikcizPrivileged.FEATURE_NOTIFICATION) {
                    notificationChanged = true
                }
            }
            if (patch.has("rootServerAllowed")) {
                updated = updated.copy(
                    rootServerAllowed =
                        patch.optBoolean("rootServerAllowed"),
                )
            }
            patch.optJSONArray("enrolments")?.let { array ->
                val enrolments = DikcizBridges.objectList(
                    patch, "enrolments",
                    DikcizPrivileged.MAXIMUM_ENROLMENTS,
                ).map { entry ->
                    val enrolment = DikcizPrivileged.Enrolment(
                        packageName = entry.optString("packageName"),
                        operationClass =
                            entry.optString("operationClass"),
                        subTarget = entry.optString("subTarget")
                            .ifEmpty { null },
                    )
                    DikcizPrivileged.validateEnrolment(enrolment)
                        ?.let { error ->
                            throw DikcizAutomationRequestException(
                                "validation_failed", error,
                            )
                        }
                    if (DikcizPrivilegedAllowlist
                            .isOwnPackage(enrolment.packageName)
                    ) {
                        throw DikcizAutomationRequestException(
                            DikcizPrivileged.ERROR_SELF,
                            "Frecency itself can never be enrolled",
                        )
                    }
                    if (enrolment.operationClass != "read" &&
                        DikcizPrivilegedAllowlist
                            .isCriticalPackage(enrolment.packageName)
                    ) {
                        throw DikcizAutomationRequestException(
                            DikcizPrivileged.ERROR_CRITICAL,
                            enrolment.packageName +
                                " is a critical package and cannot " +
                                "be enrolled for " +
                                enrolment.operationClass,
                        )
                    }
                    enrolment
                }
                if (enrolments.distinct().size != enrolments.size) {
                    throw DikcizAutomationRequestException(
                        "validation_failed", "duplicate enrolment",
                    )
                }
                updated = updated.copy(enrolments = enrolments)
            }
            patch.optJSONObject("caps")?.let { section ->
                val caps = DikcizPrivileged.Caps(
                    clearDataPerDay = section.optInt(
                        "clearDataPerDay",
                        updated.caps.clearDataPerDay,
                    ),
                    disablePerDay = section.optInt(
                        "disablePerDay", updated.caps.disablePerDay,
                    ),
                    permissionGrantPerDay = section.optInt(
                        "permissionGrantPerDay",
                        updated.caps.permissionGrantPerDay,
                    ),
                    writesPerHour = section.optInt(
                        "writesPerHour", updated.caps.writesPerHour,
                    ),
                )
                DikcizPrivileged.validateCaps(caps)?.let { error ->
                    throw DikcizAutomationRequestException(
                        "validation_failed", error,
                    )
                }
                updated = updated.copy(caps = caps)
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
            patch.optJSONObject("confirmations")?.let { section ->
                val approve = DikcizBridges.stringList(
                    section, "approve",
                    DikcizPrivileged.MAXIMUM_CONFIRMATIONS, 64,
                ).toSet()
                val deny = DikcizBridges.stringList(
                    section, "deny",
                    DikcizPrivileged.MAXIMUM_CONFIRMATIONS, 64,
                ).toSet()
                updated = updated.copy(
                    confirmations = updated.confirmations.mapNotNull {
                        entry ->
                        when {
                            entry.id in deny -> null
                            entry.id in approve &&
                                entry.status == "pending" ->
                                entry.copy(status = "approved")
                            else -> entry
                        }
                    },
                )
            }
            updated
        }
        if (shizukuDisabled) DikcizShizukuClient.unbind(context)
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
