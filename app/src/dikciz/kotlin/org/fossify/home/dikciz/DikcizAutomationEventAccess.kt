package org.fossify.home.dikciz

import org.json.JSONObject

/**
 * Decides what an automation policy lets a script see of one event.
 *
 * The event's capability, or its content counterpart, admits delivery. Content
 * fields reach the script only when the policy also grants the content
 * capability. Without it the script receives a copy of the payload with those
 * fields removed.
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
            DikcizAutomationEventType.NotificationRemoved,
            DikcizAutomationEventType.MediaSession ->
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
        // Sensor-trigger events go only to script/rule
        // subscribers whose policy carries the sensorTriggers
        // capability (checked at script dispatch). Placed
        // widgets and custom apps hold no trigger grant or
        // consent, so they never receive them, even when a
        // script subscriber has armed the sensors.
        if (event.type ==
            DikcizAutomationEventType.SensorTrigger &&
            actor?.effective?.kind in setOf(
                DikcizActorKind.HtmlWidget,
                DikcizActorKind.CustomApp,
            )
        ) {
            return false
        }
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
                DikcizAutomationEventType.MediaSession,
            ) &&
            DikcizNotificationAccess.modeFor(actor, packageName) ==
            DikcizPrivileged.MODE_HIDDEN
        ) {
            return false
        }
        if (event.type ==
            DikcizAutomationEventType.MediaSession &&
            !DikcizNotificationAccess.mediaAllowed(actor, packageName)
        ) {
            return false
        }
        return true
    }

    fun allowsDelivery(
        policy: DikcizAutomationPolicy,
        event: DikcizAutomationEvent,
    ): Boolean {
        val requiredCapability = event.locationPrecision?.capability ?: event.type.capability
        if (requiredCapability in policy.capabilities) {
            return true
        }
        val contentCapability = CONTENT_RULES[event.type]?.capability ?: return false
        return contentCapability in policy.capabilities
    }

    /**
     * Event as placed content (HTML widget / custom app) may see it:
     * widgets and custom apps hold no content consent, so every content
     * field and every notification action token is stripped, exactly as
     * for a script whose policy grants no content capability. Metadata
     * (type, package, timestamps, counts) remains.
     */
    fun placedContentEvent(event: DikcizAutomationEvent): DikcizAutomationEvent {
        val payload = JSONObject(event.payload.toString())
        CONTENT_RULES[event.type]?.payloadKeys?.forEach(payload::remove)
        payload.remove("actionTokens")
        return event.copy(payload = payload)
    }

    fun visibleEvent(
        policy: DikcizAutomationPolicy,
        event: DikcizAutomationEvent,
    ): DikcizAutomationEvent {
        val contentRule = CONTENT_RULES[event.type] ?: return event
        val visiblePayload = JSONObject(event.payload.toString())
        if (contentRule.capability !in policy.capabilities) {
            contentRule.payloadKeys.forEach(visiblePayload::remove)
        }
        // T7: notification events are metadata-only at the source
        // and action tokens are minted only inside an authorised
        // notificationsList; strip defensively so a legacy or
        // custom payload can never deliver redeemable authority.
        visiblePayload.remove("actionTokens")
        visiblePayload.remove("actionToken")
        return event.copy(payload = visiblePayload)
    }

    private data class ContentRule(
        val capability: DikcizAutomationCapability,
        val payloadKeys: Set<String>,
    )

    private const val PAYLOAD_ALBUM = "album"
    private const val PAYLOAD_ARTIST = "artist"
    private const val PAYLOAD_DESCRIPTION = "description"
    private const val PAYLOAD_LOCATION = "location"
    private const val PAYLOAD_MESSAGES = "messages"
    private const val PAYLOAD_TEXT = "text"
    private const val PAYLOAD_TEXT_TRUNCATED = "textTruncated"
    private const val PAYLOAD_TITLE = "title"
    private const val PAYLOAD_DURATION = "durationMilliseconds"

    private val NOTIFICATION_CONTENT = ContentRule(
        DikcizAutomationCapability.NotificationsContent,
        setOf(PAYLOAD_TITLE, PAYLOAD_TEXT),
    )

    private val CONTENT_RULES = mapOf(
        DikcizAutomationEventType.CalendarEvent to ContentRule(
            DikcizAutomationCapability.CalendarEventsContent,
            setOf(PAYLOAD_TITLE, PAYLOAD_DESCRIPTION, PAYLOAD_LOCATION),
        ),
        DikcizAutomationEventType.ClipboardChanged to ContentRule(
            DikcizAutomationCapability.ClipboardContent,
            setOf(PAYLOAD_TEXT, PAYLOAD_TEXT_TRUNCATED),
        ),
        DikcizAutomationEventType.MediaSession to ContentRule(
            DikcizAutomationCapability.MediaSessionsContent,
            // Duration is track content, not metadata: it
            // fingerprints the track even with title/artist/album
            // stripped.
            setOf(
                PAYLOAD_TITLE, PAYLOAD_ARTIST, PAYLOAD_ALBUM,
                PAYLOAD_DURATION,
            ),
        ),
        DikcizAutomationEventType.NotificationPosted to NOTIFICATION_CONTENT,
        DikcizAutomationEventType.NotificationRemoved to NOTIFICATION_CONTENT,
        DikcizAutomationEventType.SmsReceived to ContentRule(
            DikcizAutomationCapability.SmsContent,
            setOf(PAYLOAD_MESSAGES),
        ),
    )
}
