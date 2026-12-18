package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONObject

/**
 * Execution half of the privileged commands (design §8):
 * accessibility gesture/global commands, the
 * important-notifications projection and media control. Grant
 * checks already ran in the actor pipeline; the gates and policy
 * checks here are the handler-level authority and re-run on
 * every path.
 */
internal object DikcizPrivilegedExecution {
    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject = when (type) {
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
            foreground in DikcizBridges.OWN_PACKAGES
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

}
