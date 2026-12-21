package org.fossify.home.dikciz

import android.content.Context
import org.fossify.home.dikciz.DikcizAutomationEventType as Event

/**
 * Recheck platform access before disclosing retained event
 * payloads. Privileged-bridge events (T7 review B2) additionally
 * recheck the second gate and dormant-holder suspension for the
 * reading actor, plus hidden-app and per-app policy filtering
 * per entry: retention in the journal is not a disclosure grant,
 * and closing a gate, suspending a holder, hiding an app or
 * narrowing policy after capture must shrink what replay returns.
 */
internal class DikcizEventReplayAccess(
    private val context: Context,
    // detekt: not read here, but callers construct/pass the logger whose init installs the crash handler and refreshes its directory; dropping the parameter would drop that side effect on the replay path
    @Suppress("UnusedPrivateProperty")
    private val logger: DikcizLogger,
    private val actor: DikcizActor? = null,
) {
    private var hiddenPackages: Set<String>? = null

    private fun hidden(): Set<String> = hiddenPackages
        ?: DikcizHiddenApps.visibleTo(context, actor)
            .also { hiddenPackages = it }

    /**
     * Whether one retained entry may be disclosed to the actor:
     * false when its package is now hidden from the actor, when
     * notification policy hides it, or when a media entry's app
     * is no longer media-allowed (hidden mode trumps
     * media-allowed). Page reads omit such entries; single-entry
     * replay denies. Gate/access failures throw from [require]
     * instead, matching the other source-access rechecks.
     */
    fun visible(type: Event, packageName: String?): Boolean {
        DikcizPrivileged.attach(context)
        return replayVisible(actor, type, packageName, hidden())
    }

    fun require(type: Event) {
        when (type) {
            Event.NotificationPosted, Event.NotificationRemoved -> {
                if (!DikcizAutomationStatus.hasNotificationListenerAccess(context)) denied("notificationListener")
                DikcizPrivileged.attach(context)
                DikcizPrivileged.requireNotification(actor)
            }
            Event.AccessibilityWindow,
            Event.AccessibilityServiceState -> {
                if (!DikcizAccessibilityAutomation.isEnabled(context)) {
                    DikcizNativeCommands.failure("accessibility_not_enabled", "Enable Android Accessibility before reading retained UI events")
                }
                DikcizPrivileged.attach(context)
                DikcizPrivileged.requireAccessibility(actor)
            }
            else -> {
                val subscription = DikcizAutomationSubscription(
                    event = type, minimumIntervalMilliseconds = 0L, coalescingKey = null,
                )
                if (context.hasAndroidSubscriptionPermission(subscription)) return
                denied(when (type) {
                    Event.CalendarEvent -> "calendar"
                    Event.ContactsChanged -> "contacts"
                    Event.InterruptionFilter -> "notificationPolicy"
                    else -> "eventSource"
                })
            }
        }
    }


    private fun denied(requirement: String): Nothing = DikcizNativeCommands.failure(
        "native_permission_" + requirement,
        "Current Android source access is required before reading retained events",
    )

    companion object {
        /** Pure per-entry replay visibility, for unit tests. */
        internal fun replayVisible(
            actor: DikcizActor?,
            type: Event,
            packageName: String?,
            hiddenPackages: Set<String>,
        ): Boolean {
            if (packageName.isNullOrEmpty()) return true
            if (packageName in hiddenPackages) return false
            return when (type) {
                Event.NotificationPosted,
                Event.NotificationRemoved ->
                    DikcizNotificationAccess.modeFor(
                        actor, packageName,
                    ) != DikcizPrivileged.MODE_HIDDEN
                else -> true
            }
        }
    }
}
