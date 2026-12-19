package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * Decides what placed content and remote clients may see of one event.
 * Content fields never reach HTML widgets; metadata remains.
 *
 * Privileged-bridge events (T7 review B2) additionally recheck the
 * second gate and dormant-holder suspension for the receiving
 * actor at delivery time, and a hidden app's package never
 * reaches an actor without hidden authority: the source-side gate
 * check that admitted the event into the bus says nothing about
 * this receiver, and the gate may have closed since enqueue.
 */
internal object DikcizAutomationEventAccess {
    /** Second-gate feature an event type belongs to, if any. */
    fun gateFeature(type: DikcizAutomationEventType): String? =
        when (type) {
            DikcizAutomationEventType.AccessibilityWindow,
            DikcizAutomationEventType.AccessibilityServiceState ->
                DikcizPrivileged.FEATURE_ACCESSIBILITY
            DikcizAutomationEventType.NotificationPosted,
            DikcizAutomationEventType.NotificationRemoved ->
                DikcizPrivileged.FEATURE_NOTIFICATION
            else -> null
        }

    /** Package an event payload names, if any. */
    fun eventPackage(event: DikcizAutomationEvent): String? =
        event.payload.optString("packageName").takeIf {
            it.isNotEmpty()
        }

    /**
     * Whether [actor] may receive [event] now: the event's second
     * gate (dormant suspension included) plus hidden-app
     * filtering. [hiddenPackages] is the hide list as it applies
     * to this actor (empty when the actor holds hidden
     * authority); notification/media events for a hidden-mode
     * policy app are likewise withheld from non-owner-UI actors,
     * and media events only for media-allowed apps, matching the
     * source dispatch policy at delivery time.
     */
    fun mayDeliver(
        actor: DikcizActor?,
        event: DikcizAutomationEvent,
        hiddenPackages: Set<String>,
    ): Boolean {
        when (gateFeature(event.type)) {
            DikcizPrivileged.FEATURE_ACCESSIBILITY ->
                if (!DikcizPrivileged.accessibilityAllowed(actor)) {
                    return false
                }
            DikcizPrivileged.FEATURE_NOTIFICATION ->
                if (!DikcizPrivileged.notificationAllowed(actor)) {
                    return false
                }
        }
        val packageName = eventPackage(event) ?: return true
        if (packageName in hiddenPackages) return false
        if (event.type in setOf(
                DikcizAutomationEventType.NotificationPosted,
                DikcizAutomationEventType.NotificationRemoved,
            ) &&
            DikcizNotificationAccess.modeFor(actor, packageName) ==
            DikcizPrivileged.MODE_HIDDEN
        ) {
            return false
        }
        return true
    }


    /**
     * Event as placed content (HTML widget) may see it: widgets hold
     * no content consent, so every content field and every
     * notification action token is stripped. Metadata (type,
     * package, timestamps, counts) remains.
     */
    fun placedContentEvent(event: DikcizAutomationEvent): DikcizAutomationEvent {
        val payload = JSONObject(event.payload.toString())
        CONTENT_RULES[event.type]?.payloadKeys?.forEach(payload::remove)
        payload.remove("actionTokens")
        return event.copy(payload = payload)
    }


    private data class ContentRule(
        val payloadKeys: Set<String>,
    )

    private const val PAYLOAD_DESCRIPTION = "description"
    private const val PAYLOAD_LOCATION = "location"
    private const val PAYLOAD_TEXT = "text"
    private const val PAYLOAD_TITLE = "title"

    private val NOTIFICATION_CONTENT = ContentRule(
        setOf(PAYLOAD_TITLE, PAYLOAD_TEXT),
    )

    private val CONTENT_RULES = mapOf(
        DikcizAutomationEventType.CalendarEvent to ContentRule(
            setOf(PAYLOAD_TITLE, PAYLOAD_DESCRIPTION, PAYLOAD_LOCATION),
        ),
        DikcizAutomationEventType.NotificationPosted to NOTIFICATION_CONTENT,
        DikcizAutomationEventType.NotificationRemoved to NOTIFICATION_CONTENT,
    )
}
