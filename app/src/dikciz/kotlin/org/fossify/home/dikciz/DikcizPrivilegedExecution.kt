package org.fossify.home.dikciz

import android.content.Context
import org.json.JSONObject

/**
 * Execution half of the privileged commands (design §8):
 * accessibility gesture/global commands, the
 * important-notifications projection. Grant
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
        else -> DikcizNativeCommands.invalid()
    }

    internal fun requireNotOwnForeground(actor: DikcizActor?) {
        // Scoped actors cannot act in Frecency itself.
        val kind = actor?.effective?.kind
        if (kind in setOf(
                DikcizActorKind.OwnerUi, DikcizActorKind.OwnerToken,
            )
        ) {
            return
        }
        val foreground = runCatching {
            DikcizAccessibilityAutomation.protectedForegroundPackage()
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
        } catch (exception: DikcizAutomationRequestException) {
            throw exception
        } catch (exception: IllegalArgumentException) {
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
            ).apply { initCause(exception) }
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
            ).apply { initCause(exception) }
        }
    }

    // ---- notifications -------------------------------------------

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


}
