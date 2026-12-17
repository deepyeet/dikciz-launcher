package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import android.provider.Settings
import java.util.UUID
import org.json.JSONObject

/**
 * Execution half of the privileged commands (design §8): the
 * Shizuku facade writes/reads with enrolment, caps, per-call
 * phone confirmation and CAS undo; accessibility gesture/global
 * commands; the important-notifications projection; media
 * control. Grant checks already ran in the actor pipeline; the
 * gates, enrolment and policy checks here are the handler-level
 * authority and re-run on every path.
 */
internal object DikcizPrivilegedExecution {
    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject = when (type) {
        DikcizPrivileged.TYPE_SHIZUKU_STATUS -> shizukuStatus(context, actor)
        DikcizPrivileged.TYPE_STATE -> privilegedState(context, request, actor)
        DikcizPrivileged.TYPE_APP_STATE -> appState(context, request, actor)
        DikcizPrivileged.TYPE_PERMISSION -> permission(context, request, actor)
        DikcizPrivileged.TYPE_APPOPS -> appops(context, request, actor)
        DikcizPrivileged.TYPE_ROLE -> role(context, request, actor)
        DikcizPrivileged.TYPE_SETTING -> setting(context, request, actor)
        DikcizPrivileged.TYPE_ACCESSIBILITY_GESTURE ->
            accessibilityGesture(request, actor)
        DikcizPrivileged.TYPE_ACCESSIBILITY_GLOBAL ->
            accessibilityGlobal(request, actor)
        DikcizPrivileged.TYPE_NOTIFICATIONS_IMPORTANT ->
            notificationsImportant(context, request, actor)
        DikcizPrivileged.TYPE_MEDIA_CONTROL ->
            mediaControl(context, request, actor)
        else -> DikcizNativeCommands.invalid()
    }

    // ---- status / reads ----------------------------------------------

    private fun shizukuStatus(
        context: Context,
        actor: DikcizActor?,
    ): JSONObject {
        val status = DikcizShizukuClient.status(context)
        // Status reports the disabled state itself, so it runs
        // with the gate off; with the gate on, dormant holders
        // get nothing until reaffirmed (bridge-status shape).
        if (status.bridgeEnabled) {
            DikcizPrivileged.requireShizuku(actor)
        }
        val document = status.toJson()
        // Server identity only to owner / privileged.read holders;
        // script-bucket holders see state without uid/mode.
        val kind = actor?.effective?.kind
        if (kind in setOf(
                DikcizActorKind.Script, DikcizActorKind.Rule,
            )
        ) {
            document.put("serverUid", JSONObject.NULL)
                .put("serverMode", JSONObject.NULL)
        }
        return document
    }

    private fun privilegedState(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireShizuku(actor)
        val kind = request.getString("kind")
        val packageName = request.optString("packageName")
        when (kind) {
            "package" -> {
                requireTargetPackage(packageName, destructive = false)
                DikcizPrivileged.requireEnrolled(packageName, "read")
                return DikcizShizukuClient.readState(
                    context, "package", packageName, "",
                ).withoutOk()
            }
            "permission" -> {
                requireTargetPackage(packageName, destructive = false)
                DikcizPrivileged.requireEnrolled(
                    packageName, "permission",
                    request.getString("permission"),
                )
                return DikcizShizukuClient.readState(
                    context, "permission", packageName,
                    request.getString("permission"),
                ).withoutOk()
            }
            "appops" -> {
                requireTargetPackage(packageName, destructive = false)
                DikcizPrivileged.requireEnrolled(
                    packageName, "appops", request.getString("op"),
                )
                return DikcizShizukuClient.readState(
                    context, "appops", packageName,
                    request.getString("op"),
                ).withoutOk()
            }
            "role" -> {
                requireTargetPackage(packageName, destructive = false)
                DikcizPrivileged.requireEnrolled(
                    packageName, "role", request.getString("role"),
                )
                return DikcizShizukuClient.readState(
                    context, "role", packageName,
                    request.getString("role"),
                ).withoutOk()
            }
            "setting" -> return DikcizShizukuClient.readState(
                context, "setting", "", request.getString("settingId"),
            ).withoutOk()
            else -> DikcizNativeCommands.invalid()
        }
    }

    private fun JSONObject.withoutOk(): JSONObject =
        JSONObject(toString()).apply { remove("ok") }

    private fun requireTargetPackage(
        packageName: String,
        destructive: Boolean,
    ) {
        if (DikcizPrivilegedAllowlist.isOwnPackage(packageName)) {
            throw DikcizAutomationRequestException(
                DikcizPrivileged.ERROR_SELF,
                "Privileged operations on Frecency itself are " +
                    "phone-only and never cross the facade",
            )
        }
        if (destructive &&
            DikcizPrivilegedAllowlist.isCriticalPackage(packageName)
        ) {
            throw DikcizAutomationRequestException(
                DikcizPrivileged.ERROR_CRITICAL,
                "$packageName is a critical package; destructive " +
                    "privileged operations are refused",
            )
        }
    }

    private fun digest(parts: List<String>): String =
        DikcizBridges.sha256Hex(parts.joinToString("|"))

    private fun recordUndo(
        actor: DikcizActor?,
        operation: String,
        summary: String,
        target: JSONObject,
        before: JSONObject,
        after: JSONObject,
    ): String {
        val undoId = UUID.randomUUID().toString()
        DikcizPrivileged.recordUndo(
            DikcizPrivileged.UndoEntry(
                undoId = undoId,
                at = System.currentTimeMillis(),
                actorLabel = DikcizNotificationAccess.actorLabel(actor),
                operation = operation,
                summary = summary,
                target = target,
                before = before,
                after = after,
            ),
        )
        return undoId
    }

    // ---- facade writes --------------------------------------------------

    private fun appState(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireShizuku(actor)
        val packageName = request.getString("packageName")
        val action = request.getString("action")
        requireTargetPackage(packageName, destructive = action != "enable")
        DikcizPrivileged.requireEnrolled(packageName, "appState")
        val before = DikcizShizukuClient.readState(
            context, "package", packageName, "",
        ).withoutOk()
        if ((action == "disable" && !before.optBoolean("enabled", true)) ||
            (action == "enable" && before.optBoolean("enabled", false))
        ) {
            return JSONObject().put("state", "already_satisfied")
                .put("packageName", packageName).put("action", action)
                .put("before", before).put("after", before)
        }
        val needsConfirmation = action == "clearData" ||
            (action == "disable" &&
                isLauncherImeOrTelephony(context, packageName))
        if (needsConfirmation) {
            DikcizPrivileged.requireConfirmation(
                actor,
                digest(listOf("appState", packageName, action)),
                "$action $packageName",
            )
        }
        DikcizPrivileged.spendWrite(
            when (action) {
                "clearData" -> "clearData"
                "disable" -> "disable"
                else -> null
            },
        )
        val after = DikcizShizukuClient.appState(
            context, packageName, action,
        ).withoutOk()
        val result = JSONObject().put("state", "executed")
            .put("packageName", packageName).put("action", action)
            .put("before", before).put("after", after)
        if (action in setOf("disable", "enable")) {
            result.put(
                "undoId",
                recordUndo(
                    actor, DikcizPrivileged.TYPE_APP_STATE,
                    "$action $packageName",
                    JSONObject().put("packageName", packageName),
                    JSONObject().put(
                        "enabled", before.optBoolean("enabled"),
                    ),
                    JSONObject().put(
                        "enabled", after.optBoolean("enabled"),
                    ),
                ),
            )
        } else {
            result.put("undoable", false)
        }
        return result
    }

    private fun isLauncherImeOrTelephony(
        context: Context,
        packageName: String,
    ): Boolean {
        val manager = context.packageManager
        val home = manager.resolveActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME),
            0,
        )?.activityInfo?.packageName
        if (packageName == home) return true
        val ime = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD,
        )?.substringBefore('/')
        if (packageName == ime) return true
        val dialer = runCatching {
            context.getSystemService(android.telecom.TelecomManager::class.java)
                ?.defaultDialerPackage
        }.getOrNull()
        if (packageName == dialer) return true
        val sms = runCatching {
            android.provider.Telephony.Sms.getDefaultSmsPackage(context)
        }.getOrNull()
        return packageName == sms
    }

    private fun permission(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireShizuku(actor)
        val packageName = request.getString("packageName")
        val permission = request.getString("permission")
        val action = request.getString("action")
        requireTargetPackage(packageName, destructive = true)
        DikcizPrivileged.requireEnrolled(
            packageName, "permission", permission,
        )
        val before = DikcizShizukuClient.readState(
            context, "permission", packageName, permission,
        ).withoutOk()
        val granted = before.optBoolean("granted")
        if ((action == "grant" && granted) ||
            (action == "revoke" && !granted)
        ) {
            return JSONObject().put("state", "already_satisfied")
                .put("packageName", packageName)
                .put("permission", permission).put("action", action)
                .put("before", before).put("after", before)
        }
        if (action == "grant") {
            DikcizPrivileged.requireConfirmation(
                actor,
                digest(listOf("permission", packageName, permission, action)),
                "grant $permission to $packageName",
            )
        }
        DikcizPrivileged.spendWrite(
            if (action == "grant") "permissionGrant" else null,
        )
        val after = DikcizShizukuClient.permission(
            context, packageName, permission, action,
        ).withoutOk()
        return JSONObject().put("state", "executed")
            .put("packageName", packageName)
            .put("permission", permission).put("action", action)
            .put("before", before).put("after", after)
            .put(
                "undoId",
                recordUndo(
                    actor, DikcizPrivileged.TYPE_PERMISSION,
                    "$action $permission for $packageName",
                    JSONObject().put("packageName", packageName)
                        .put("permission", permission),
                    JSONObject().put("granted", granted),
                    JSONObject().put(
                        "granted", after.optBoolean("granted"),
                    ),
                ),
            )
    }

    private fun appops(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireShizuku(actor)
        val packageName = request.getString("packageName")
        val op = request.getString("op")
        val mode = request.getString("mode")
        requireTargetPackage(packageName, destructive = true)
        DikcizPrivileged.requireEnrolled(packageName, "appops", op)
        val before = DikcizShizukuClient.readState(
            context, "appops", packageName, op,
        ).withoutOk()
        if (before.optString("mode") == mode) {
            return JSONObject().put("state", "already_satisfied")
                .put("packageName", packageName).put("op", op)
                .put("mode", mode)
                .put("before", before).put("after", before)
        }
        DikcizPrivileged.spendWrite(null)
        val after = DikcizShizukuClient.appops(
            context, packageName, op, mode,
        ).withoutOk()
        val beforeMode = before.optString("mode")
        val result = JSONObject().put("state", "executed")
            .put("packageName", packageName).put("op", op)
            .put("mode", mode)
            .put("before", before).put("after", after)
        if (beforeMode in DikcizPrivilegedAllowlist.APPOP_MODES) {
            result.put(
                "undoId",
                recordUndo(
                    actor, DikcizPrivileged.TYPE_APPOPS,
                    "appops $op=$mode for $packageName",
                    JSONObject().put("packageName", packageName)
                        .put("op", op),
                    JSONObject().put("mode", beforeMode),
                    JSONObject().put("mode", after.optString("mode")),
                ),
            )
        } else {
            result.put("undoable", false)
                .put("undoNote", "previous mode was not readable")
        }
        return result
    }

    private fun role(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireShizuku(actor)
        val role = request.getString("role")
        val packageName = request.getString("packageName")
        requireTargetPackage(packageName, destructive = true)
        DikcizPrivileged.requireEnrolled(packageName, "role", role)
        val before = DikcizShizukuClient.readState(
            context, "role", packageName, role,
        ).withoutOk()
        val holders = before.optJSONArray("holders")?.let { array ->
            (0 until array.length()).map { array.optString(it) }
        }.orEmpty()
        if (holders == listOf(packageName)) {
            return JSONObject().put("state", "already_satisfied")
                .put("role", role).put("packageName", packageName)
                .put("before", before).put("after", before)
        }
        if (role == "home") {
            DikcizPrivileged.requireConfirmation(
                actor,
                digest(listOf("role", role, packageName)),
                "make $packageName the home app",
            )
        }
        DikcizPrivileged.spendWrite(null)
        val after = DikcizShizukuClient.role(
            context, role, packageName,
        ).withoutOk()
        val result = JSONObject().put("state", "executed")
            .put("role", role).put("packageName", packageName)
            .put("before", before).put("after", after)
        val previous = holders.singleOrNull()
        if (previous != null && previous != packageName &&
            !DikcizPrivilegedAllowlist.isCriticalPackage(previous) &&
            DikcizPrivileged.state().enrolled(previous, "role", role)
        ) {
            result.put(
                "undoId",
                recordUndo(
                    actor, DikcizPrivileged.TYPE_ROLE,
                    "role $role to $packageName",
                    JSONObject().put("role", role)
                        .put("packageName", packageName)
                        .put("previousHolder", previous),
                    JSONObject().put(
                        "holders",
                        org.json.JSONArray(holders),
                    ),
                    JSONObject().put(
                        "holders",
                        after.optJSONArray("holders")
                            ?: org.json.JSONArray(),
                    ),
                ),
            )
        } else {
            result.put("undoable", false)
                .put(
                    "undoNote",
                    "no single enrolled previous holder to restore",
                )
        }
        return result
    }

    private fun setting(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireShizuku(actor)
        val settingId = request.getString("settingId")
        val value = request.opt("value")
        val stored = DikcizPrivilegedAllowlist
            .settingStoredValue(settingId, value)
        val before = DikcizShizukuClient.readState(
            context, "setting", "", settingId,
        ).withoutOk()
        if (before.optString("storedValue") == stored &&
            !before.isNull("storedValue")
        ) {
            return JSONObject().put("state", "already_satisfied")
                .put("settingId", settingId)
                .put("before", before).put("after", before)
        }
        DikcizPrivileged.spendWrite(null)
        val after = DikcizShizukuClient.setting(
            context, settingId, stored,
        ).withoutOk()
        val result = JSONObject().put("state", "executed")
            .put("settingId", settingId)
            .put("before", before).put("after", after)
        val beforeStored = before.optString("storedValue")
            .takeIf { !before.isNull("storedValue") && it.isNotEmpty() }
        val beforeTyped = DikcizPrivilegedAllowlist
            .settingValueFromStored(settingId, beforeStored)
        if (beforeStored != null && beforeTyped != null &&
            DikcizPrivilegedAllowlist
                .validateSettingValue(settingId, beforeTyped) == null
        ) {
            result.put(
                "undoId",
                recordUndo(
                    actor, DikcizPrivileged.TYPE_SETTING,
                    "setting $settingId",
                    JSONObject().put("settingId", settingId),
                    JSONObject().put("storedValue", beforeStored),
                    JSONObject().put("storedValue", stored),
                ),
            )
        } else {
            result.put("undoable", false)
                .put(
                    "undoNote",
                    "previous value was unset or outside the " +
                        "allowlisted range",
                )
        }
        return result
    }

    // ---- accessibility commands -----------------------------------------

    private fun requireNotOwnForeground(actor: DikcizActor?) {
        // Scoped actors cannot act in Frecency itself.
        val kind = actor?.effective?.kind
        if (kind in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            return
        }
        val foreground = runCatching {
            DikcizAccessibilityAutomation.foregroundPackage()
        }.getOrNull()
        if (foreground != null &&
            DikcizPrivilegedAllowlist.isOwnPackage(foreground)
        ) {
            throw DikcizAutomationRequestException(
                DikcizRemotePolicy.ERROR_DENIED,
                "Scoped accessibility control cannot act in Frecency",
            )
        }
    }

    private fun accessibilityGesture(
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireAccessibility(actor)
        requireNotOwnForeground(actor)
        val kind = DikcizAccessibilityGestureKind.fromPersistedValue(
            request.getString("gesture"),
        ) ?: DikcizNativeCommands.invalid("unknown gesture")
        val gesture = try {
            DikcizAccessibilityGesture.fromFields(
                request.getString("snapshotId"),
                kind,
                request.optLong("durationMilliseconds", -1)
                    .takeIf { it > 0 },
                request.optBoolean("humanize", false),
                request.optInt("targetWidth", -1).takeIf { it > 0 },
                request.optInt("targetHeight", -1).takeIf { it > 0 },
            ) { field ->
                if (!request.has(field)) {
                    DikcizNativeCommands.invalid(
                        "gesture coordinate $field is required",
                    )
                }
                request.getInt(field)
            }
        } catch (exception: IllegalArgumentException) {
            if (exception is DikcizAutomationRequestException) {
                throw exception
            }
            DikcizNativeCommands.invalid(
                exception.message ?: "invalid gesture",
            )
        }
        return try {
            DikcizAccessibilityAutomation.performGesture(
                gesture, actor = actor,
            )
        } catch (exception: DikcizAccessibilityAutomationException) {
            throw DikcizAutomationRequestException(
                exception.code, exception.message.orEmpty(),
            )
        }
    }

    private fun accessibilityGlobal(
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.requireAccessibility(actor)
        requireNotOwnForeground(actor)
        return try {
            DikcizAccessibilityAutomation.performGlobalAction(
                request.getString("action"), actor,
            )
        } catch (exception: DikcizAccessibilityAutomationException) {
            throw DikcizAutomationRequestException(
                exception.code, exception.message.orEmpty(),
            )
        }
    }

    // ---- notifications / media -------------------------------------------

    private fun notificationsImportant(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Placed widgets: only owner-enrolled widget addresses.
        if (actor?.effective?.kind == DikcizActorKind.HtmlWidget) {
            val address = actor.effective.id
            if (address !in DikcizPrivileged.notificationPolicy()
                    .importantWidgetAddresses
            ) {
                throw DikcizAutomationRequestException(
                    DikcizActorPipeline.ERROR_DENIED,
                    "This widget address is not enrolled for the " +
                        "important-notifications projection; the " +
                        "owner enrols it on the phone in Privileged " +
                        "settings",
                )
            }
        }
        return DikcizNotificationAccess.important(
            context, actor, request.optInt("limit", 10),
        )
    }

    private fun mediaControl(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPrivileged.attach(context)
        DikcizPrivileged.requireNotification(actor)
        if (!DikcizAutomationStatus.hasNotificationListenerAccess(context)) {
            DikcizNativeCommands.failure(
                "native_permission_notificationListener",
                "Enable Android notification-listener access",
            )
        }
        val packageName = request.getString("packageName")
        if (packageName in DikcizHiddenApps.visibleTo(context, actor) ||
            !DikcizNotificationAccess.mediaAllowed(actor, packageName)
        ) {
            throw DikcizAutomationRequestException(
                DikcizPrivileged.ERROR_NOT_ENROLLED,
                "$packageName is not media-allowed in the " +
                    "notification policy; the owner allows apps on " +
                    "the phone in Privileged settings",
            )
        }
        val command = DikcizMediaControlCommand.fromPersistedValue(
            request.getString("command"),
        ) ?: DikcizNativeCommands.invalid("unknown media command")
        val controller = DikcizNotificationAccess.mediaControllers(context)
            .firstOrNull { it.packageName == packageName }
            ?: DikcizNativeCommands.failure(
                DikcizNativeCommands.ERROR_NOT_FOUND,
                "No active media session for $packageName",
            )
        DikcizNotificationAccess.dispatchMedia(
            controller, command,
            request.optLong("positionMilliseconds", -1)
                .takeIf { it >= 0 },
        )
        return JSONObject().put("state", "submitted")
            .put("packageName", packageName)
            .put("command", command.persistedValue)
    }

    // ---- privileged undo ---------------------------------------------------

    /**
     * Live state projection for one undo entry, in the same shape
     * as its before/after, or null when unreadable.
     */
    internal fun liveState(
        context: Context,
        entry: DikcizPrivileged.UndoEntry,
    ): JSONObject? = runCatching {
        val target = entry.target
        when (entry.operation) {
            DikcizPrivileged.TYPE_APP_STATE -> JSONObject().put(
                "enabled",
                DikcizShizukuClient.readState(
                    context, "package",
                    target.getString("packageName"), "",
                ).optBoolean("enabled"),
            )
            DikcizPrivileged.TYPE_PERMISSION -> JSONObject().put(
                "granted",
                DikcizShizukuClient.readState(
                    context, "permission",
                    target.getString("packageName"),
                    target.getString("permission"),
                ).optBoolean("granted"),
            )
            DikcizPrivileged.TYPE_APPOPS -> JSONObject().put(
                "mode",
                DikcizShizukuClient.readState(
                    context, "appops",
                    target.getString("packageName"),
                    target.getString("op"),
                ).optString("mode"),
            )
            DikcizPrivileged.TYPE_ROLE -> JSONObject().put(
                "holders",
                DikcizShizukuClient.readState(
                    context, "role",
                    target.getString("packageName"),
                    target.getString("role"),
                ).optJSONArray("holders") ?: org.json.JSONArray(),
            )
            DikcizPrivileged.TYPE_SETTING -> JSONObject().put(
                "storedValue",
                DikcizShizukuClient.readState(
                    context, "setting", "",
                    target.getString("settingId"),
                ).optString("storedValue"),
            )
            else -> null
        }
    }.getOrNull()

    /**
     * The forward call an undo would make to restore [entry]'s
     * before-state, synthesised in the forward command's own
     * request shape so selector grants and policy rules see the
     * applied target (action/package/permission/op/role/setting),
     * never the undoApply wrapper. Null when the retained entry
     * does not describe a currently allowlisted forward call
     * (tampered or pre-allowlist state): undo then fails closed
     * instead of deriving a write from unvalidated fields. Pure
     * for unit tests.
     */
    internal fun undoForwardRequest(
        entry: DikcizPrivileged.UndoEntry,
    ): JSONObject? {
        val target = entry.target
        fun packageName(field: String): String? =
            target.optString(field).takeIf {
                DikcizBridges.isPackageName(it)
            }
        return when (entry.operation) {
            DikcizPrivileged.TYPE_APP_STATE -> {
                val enabled = entry.before.opt("enabled") as? Boolean
                    ?: return null
                JSONObject()
                    .put("packageName", packageName("packageName")
                        ?: return null)
                    .put("action", if (enabled) "enable" else "disable")
            }
            DikcizPrivileged.TYPE_PERMISSION -> {
                val permission = target.optString("permission")
                if (!DikcizPrivileged.isPermissionName(permission)) {
                    return null
                }
                val granted = entry.before.opt("granted") as? Boolean
                    ?: return null
                JSONObject()
                    .put("packageName", packageName("packageName")
                        ?: return null)
                    .put("permission", permission)
                    .put("action", if (granted) "grant" else "revoke")
            }
            DikcizPrivileged.TYPE_APPOPS -> {
                val op = target.optString("op")
                val mode = entry.before.optString("mode")
                if (op !in DikcizPrivilegedAllowlist.APPOPS ||
                    mode !in DikcizPrivilegedAllowlist.APPOP_MODES
                ) {
                    return null
                }
                JSONObject()
                    .put("packageName", packageName("packageName")
                        ?: return null)
                    .put("op", op).put("mode", mode)
            }
            DikcizPrivileged.TYPE_ROLE -> {
                val role = target.optString("role")
                if (role !in DikcizPrivilegedAllowlist.ROLES) {
                    return null
                }
                JSONObject().put("role", role)
                    .put("packageName", packageName("previousHolder")
                        ?: return null)
            }
            DikcizPrivileged.TYPE_SETTING -> {
                val settingId = target.optString("settingId")
                val stored = entry.before.optString("storedValue")
                    .takeIf { it.isNotEmpty() } ?: return null
                val value = DikcizPrivilegedAllowlist
                    .settingValueFromStored(settingId, stored)
                    ?: return null
                if (DikcizPrivilegedAllowlist
                        .validateSettingValue(settingId, value) != null
                ) {
                    return null
                }
                JSONObject().put("settingId", settingId)
                    .put("value", value)
            }
            else -> null
        }
    }

    /**
     * Handler-level forward checks for an undo restore, in the
     * forward handlers' order: own/critical-package floors and
     * dimensional enrolment for the restore target. Selector and
     * policy checks run through the actor pipeline on
     * [undoForwardRequest]; confirmation and caps are spent in
     * [applyUndo] after the CAS precondition holds, so a conflict
     * burns neither. Throws exactly as the forward call would.
     */
    internal fun requireUndoForwardTarget(
        entry: DikcizPrivileged.UndoEntry,
        request: JSONObject,
    ) {
        when (entry.operation) {
            DikcizPrivileged.TYPE_APP_STATE -> {
                val packageName = request.getString("packageName")
                requireTargetPackage(
                    packageName,
                    destructive =
                        request.getString("action") != "enable",
                )
                DikcizPrivileged.requireEnrolled(packageName, "appState")
            }
            DikcizPrivileged.TYPE_PERMISSION -> {
                val packageName = request.getString("packageName")
                requireTargetPackage(packageName, destructive = true)
                DikcizPrivileged.requireEnrolled(
                    packageName, "permission",
                    request.getString("permission"),
                )
            }
            DikcizPrivileged.TYPE_APPOPS -> {
                val packageName = request.getString("packageName")
                requireTargetPackage(packageName, destructive = true)
                DikcizPrivileged.requireEnrolled(
                    packageName, "appops", request.getString("op"),
                )
            }
            DikcizPrivileged.TYPE_ROLE -> {
                // The restore target is the previous holder; its
                // enrolment is what the forward role call checks.
                val packageName = request.getString("packageName")
                requireTargetPackage(packageName, destructive = true)
                DikcizPrivileged.requireEnrolled(
                    packageName, "role", request.getString("role"),
                )
            }
            DikcizPrivileged.TYPE_SETTING -> Unit
            else -> DikcizNativeCommands.invalid("unknown undo domain")
        }
    }

    /**
     * Destructive cap class the forward restore would spend, or
     * null for a plain hourly-cap write. Pure for unit tests.
     */
    internal fun undoCapClass(
        entry: DikcizPrivileged.UndoEntry,
        request: JSONObject,
    ): String? = when {
        entry.operation == DikcizPrivileged.TYPE_APP_STATE &&
            request.optString("action") == "disable" -> "disable"
        entry.operation == DikcizPrivileged.TYPE_PERMISSION &&
            request.optString("action") == "grant" ->
            "permissionGrant"
        else -> null
    }

    /**
     * Per-call phone confirmation the forward restore would need,
     * with the forward call's exact digest and summary so the
     * owner approves the same operation and the retrying undoApply
     * claims it once. Null when the forward call needs none.
     */
    private fun undoConfirmation(
        context: Context,
        entry: DikcizPrivileged.UndoEntry,
        request: JSONObject,
    ): Pair<String, String>? = undoConfirmationPlan(
        entry, request,
        isLauncherImeOrTelephony = entry.operation ==
            DikcizPrivileged.TYPE_APP_STATE &&
            isLauncherImeOrTelephony(
                context, request.optString("packageName"),
            ),
    )

    /** Pure confirmation plan for unit tests. */
    internal fun undoConfirmationPlan(
        entry: DikcizPrivileged.UndoEntry,
        request: JSONObject,
        isLauncherImeOrTelephony: Boolean,
    ): Pair<String, String>? = when (entry.operation) {
        DikcizPrivileged.TYPE_APP_STATE -> {
            val packageName = request.getString("packageName")
            val action = request.getString("action")
            if (action == "disable" && isLauncherImeOrTelephony) {
                digest(listOf("appState", packageName, action)) to
                    "$action $packageName"
            } else {
                null
            }
        }
        DikcizPrivileged.TYPE_PERMISSION -> {
            val packageName = request.getString("packageName")
            val permission = request.getString("permission")
            if (request.getString("action") == "grant") {
                digest(
                    listOf("permission", packageName, permission, "grant"),
                ) to "grant $permission to $packageName"
            } else {
                null
            }
        }
        DikcizPrivileged.TYPE_ROLE -> {
            val role = request.getString("role")
            val packageName = request.getString("packageName")
            if (role == "home") {
                digest(listOf("role", role, packageName)) to
                    "make $packageName the home app"
            } else {
                null
            }
        }
        else -> null
    }

    /** Safe-mode refusal for privileged undo, pure for tests. */
    internal fun requireUndoNotSafeMode(
        safeMode: Boolean? = DikcizRuntimeState.safeMode,
    ) {
        if (safeMode == true) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Safe mode blocks privileged undo; restart normally " +
                    "before restoring privileged state",
            )
        }
    }

    /**
     * CAS undo apply (R8): restore only if current == recorded
     * after; otherwise undo_conflict and change nothing. The
     * read-compare-write is not atomic against a third party
     * (documented residual): the post-write re-read verifies and
     * a mismatch is reported, never silently claimed.
     *
     * Undo is a forward privileged write, not a bypass around
     * one (T7 review B1): safe mode refuses it outright (the
     * config-domain undoApply cell is safe-mode-allowed for
     * recovery, which must not arm the Shizuku facade), and the
     * restore re-runs every forward check — gate and
     * dormant-holder suspension, own/critical floors, dimensional
     * enrolment, selector grant and policy on the synthesised
     * forward request, per-call phone confirmation where the
     * forward call needs it, and the destructive/hourly caps for
     * the restore's own class. Revoking an enrolment, narrowing
     * policy, exhausting a cap or disabling the gate therefore
     * stops a retained undo exactly as it stops the forward call.
     */
    internal fun applyUndo(
        context: Context,
        entry: DikcizPrivileged.UndoEntry,
        actor: DikcizActor?,
        expectedCurrentRevision: String,
    ): JSONObject {
        requireUndoNotSafeMode()
        val origin = actor ?: throw DikcizAutomationRequestException(
            DikcizActorPipeline.ERROR_DENIED,
            "Privileged undo requires an actor",
        )
        DikcizPrivileged.attach(context)
        DikcizPrivileged.requireShizuku(origin)
        val forward = undoForwardRequest(entry)
            ?: throw DikcizAutomationRequestException(
                "undo_unavailable",
                "Retained privileged undo entry does not describe " +
                    "an allowlisted forward operation",
            )
        requireUndoForwardTarget(entry, forward)
        val live = liveState(context, entry)
            ?: throw DikcizAutomationRequestException(
                "undo_unavailable",
                "Current privileged state is unreadable; undo " +
                    "cannot verify its CAS precondition",
            )
        val liveRevision = entry.revisionOf(live)
        if (liveRevision != expectedCurrentRevision ||
            liveRevision != entry.revisionOf(entry.after)
        ) {
            throw DikcizAutomationRequestException(
                "undo_conflict",
                "Current state no longer matches the recorded " +
                    "after-state; nothing was changed",
            )
        }
        // Selector grant + policy (rate/confirmation/dry-run) on
        // the forward request, committing under a fresh execution
        // identity: a holder whose grant was narrowed to another
        // action/package, or a policy rule naming this target,
        // denies the restore even though undoApply itself passed.
        DikcizActorPipeline.requireInnerCommand(
            origin, entry.operation, forward,
            executionId = DikcizActorPipeline.newExecutionId(),
        )
        undoConfirmation(context, entry, forward)?.let {
            (confirmationDigest, summary) ->
            DikcizPrivileged.requireConfirmation(
                origin, confirmationDigest, summary,
            )
        }
        DikcizPrivileged.spendWrite(undoCapClass(entry, forward))
        val target = entry.target
        when (entry.operation) {
            DikcizPrivileged.TYPE_APP_STATE ->
                DikcizShizukuClient.appState(
                    context, target.getString("packageName"),
                    forward.getString("action"),
                )
            DikcizPrivileged.TYPE_PERMISSION ->
                DikcizShizukuClient.permission(
                    context, target.getString("packageName"),
                    target.getString("permission"),
                    forward.getString("action"),
                )
            DikcizPrivileged.TYPE_APPOPS ->
                DikcizShizukuClient.appops(
                    context, target.getString("packageName"),
                    target.getString("op"),
                    forward.getString("mode"),
                )
            DikcizPrivileged.TYPE_ROLE ->
                DikcizShizukuClient.role(
                    context, target.getString("role"),
                    target.getString("previousHolder"),
                )
            DikcizPrivileged.TYPE_SETTING ->
                DikcizShizukuClient.setting(
                    context, target.getString("settingId"),
                    entry.before.getString("storedValue"),
                )
            else -> DikcizNativeCommands.invalid("unknown undo domain")
        }
        val restored = liveState(context, entry)
        val verified = restored != null &&
            entry.revisionOf(restored) ==
            entry.revisionOf(entry.before)
        // The undo is itself journaled (redoable).
        val redoId = recordUndo(
            actor, entry.operation, "Undo: " + entry.summary,
            entry.target, entry.after, entry.before,
        )
        return JSONObject()
            .put("state", if (verified) "applied" else "unverified")
            .put("undoId", entry.undoId)
            .put("redoUndoId", redoId)
            .put("domain", "privileged")
            .put("verified", verified)
    }
}
