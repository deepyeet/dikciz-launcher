package org.fossify.home.dikciz

import android.content.Context
import android.content.Intent
import org.json.JSONObject

/**
 * Change-feed completion (design §4.3): the journal-always event set.
 *
 * These events are appended to the durable journal whether or not any
 * script subscribes, so a named consumer can rely on the feed for
 * auto-filing and reconciliation workflows: read with a durable cursor,
 * ack after handling, handle `historyGap`. Payloads are metadata only
 * (design B8): revisions, actor labels, counts, package names, card
 * ids/actions. Never configuration content, card title/body text, or
 * notification title/text/action tokens.
 *
 * `appLaunched` is the usage event: launches performed through this
 * launcher, recorded at launch time. There is deliberately no periodic
 * usage-stats polling event (battery and privacy cost for a feed
 * nobody may read); aggregate usage stays pull-based.
 */
internal object DikcizChangeFeed {
    /** Event names a change-feed-only consumer may read (events.read.v2). */
    val JOURNAL_ALWAYS_TYPES = setOf(
        DikcizAutomationEventType.ConfigChanged,
        DikcizAutomationEventType.PackageChanged,
        DikcizAutomationEventType.AppLaunched,
        DikcizAutomationEventType.AgentCardPosted,
        DikcizAutomationEventType.AgentCardAction,
        DikcizAutomationEventType.ProfileChanged,
        DikcizAutomationEventType.ContextModeChanged,
    )

    /**
     * T4 feed types (grant epoch 3). events.read.v2 /
     * commandChangeFeed holders never receive these; only
     * events.read.v3 / commandChangeFeedT4 (or the owner) unlock
     * them, so adding the types widened nobody (G1).
     */
    val T4_FEED_TYPES = setOf(
        DikcizAutomationEventType.ProfileChanged,
        DikcizAutomationEventType.ContextModeChanged,
    )

    val T4_FEED_NAMES: Set<String> =
        T4_FEED_TYPES.map(DikcizAutomationEventType::persistedValue).toSet()

    val JOURNAL_ALWAYS_NAMES: Set<String> =
        JOURNAL_ALWAYS_TYPES.map(DikcizAutomationEventType::persistedValue).toSet()

    /**
     * Event types introduced with the T2 change feed (grant epoch 2).
     * `packageChanged` predates T2 and stays in the legacy epoch.
     * Legacy-epoch holders (events.read, explicit journal grants,
     * script commandAudit) must never receive these types, live or
     * from the journal; only events.read.v2 / commandChangeFeed
     * (or the owner) unlock them (G1, 0.42.1 review).
     */
    val NEW_FEED_TYPES = setOf(
        DikcizAutomationEventType.ConfigChanged,
        DikcizAutomationEventType.AppLaunched,
        DikcizAutomationEventType.AgentCardPosted,
        DikcizAutomationEventType.AgentCardAction,
    )

    val NEW_FEED_NAMES: Set<String> =
        NEW_FEED_TYPES.map(DikcizAutomationEventType::persistedValue).toSet()

    /**
     * Live websocket delivery by grant epoch. A null [feedType] is a
     * legacy control-plane event (command completion and peers) and
     * keeps the pre-T2 events.read gate. New feed types require
     * events.read.v2; every other automation event requires
     * events.read. Holding one epoch never implies the other.
     */
    fun liveDeliveryAllowed(
        permissions: Set<String>,
        isOwner: Boolean,
        feedType: String?,
    ): Boolean {
        if (isOwner) return true
        return when {
            feedType != null && feedType in T4_FEED_NAMES ->
                DikcizRemotePolicy.PERMISSION_EVENTS_READ_V3 in permissions
            feedType != null && feedType in NEW_FEED_NAMES ->
                DikcizRemotePolicy.PERMISSION_EVENTS_READ_V2 in permissions ||
                    DikcizRemotePolicy.PERMISSION_EVENTS_READ_V3 in permissions
            else ->
                DikcizRemotePolicy.PERMISSION_EVENTS_READ in permissions
        }
    }

    fun isJournalAlways(type: DikcizAutomationEventType): Boolean =
        type in JOURNAL_ALWAYS_TYPES

    private fun emit(
        context: Context,
        type: DikcizAutomationEventType,
        source: String,
        coalescingKey: String,
        payload: JSONObject,
    ) {
        // Journal-first, then script/widget dispatch through the bus.
        // The bus appends to the journal itself; emitting through it
        // keeps one ordering for journal, scripts and live listeners.
        DikcizAutomationEventBus.enqueue(
            context,
            DikcizAutomationEvent(
                type = type,
                source = source,
                timestampMilliseconds = System.currentTimeMillis(),
                coalescingKey = coalescingKey,
                payload = payload,
            ),
        )
    }

    /**
     * A structural configuration save committed. [summary] carries
     * counts only; the document itself never enters the feed.
     */
    fun configChanged(
        context: Context,
        actorLabel: String,
        commandType: String,
        beforeRevision: String?,
        afterRevision: String,
        undoId: String?,
        pageCount: Int,
        widgetCount: Int,
    ) {
        if (beforeRevision == afterRevision) return
        emit(
            context,
            DikcizAutomationEventType.ConfigChanged,
            "config",
            "config:$afterRevision",
            JSONObject()
                .put("configRevision", afterRevision)
                .put("previousConfigRevision", beforeRevision ?: JSONObject.NULL)
                .put("actor", actorLabel)
                .put("commandType", commandType)
                .put("undoId", undoId ?: JSONObject.NULL)
                .put("pageCount", pageCount)
                .put("widgetCount", widgetCount),
        )
    }

    // The home activity and the automation service can both receive
    // the same package broadcast; the feed records it once.
    private val recentPackageEvents = HashMap<String, Long>()

    /** Package install/remove/replace/change, from the system broadcast. */
    fun packageChanged(context: Context, intent: Intent) {
        val packageName = intent.data
            ?.takeIf { it.scheme == "package" }
            ?.schemeSpecificPart
            ?: return
        if (packageName.length > 255 ||
            !Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
                .matches(packageName)
        ) {
            return
        }
        val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
        val change = when (intent.action) {
            Intent.ACTION_PACKAGE_ADDED -> if (replacing) return else "installed"
            Intent.ACTION_PACKAGE_REMOVED -> if (replacing) return else "removed"
            Intent.ACTION_PACKAGE_REPLACED -> "updated"
            Intent.ACTION_PACKAGE_CHANGED -> "changed"
            else -> return
        }
        synchronized(recentPackageEvents) {
            val now = System.currentTimeMillis()
            val key = "$change:$packageName"
            if (now - (recentPackageEvents[key] ?: 0L) < 2000L) return
            recentPackageEvents[key] = now
            recentPackageEvents.entries.removeAll { now - it.value > 60_000L }
        }
        emit(
            context,
            DikcizAutomationEventType.PackageChanged,
            "package:$packageName",
            "package:$packageName",
            JSONObject()
                .put("change", change)
                .put("packageName", packageName)
                .put("replacing", replacing),
        )
    }

    /** A launch performed through this launcher (usage metadata). */
    fun appLaunched(context: Context, component: String, actorLabel: String) {
        val packageName = component.substringBefore('/', "")
        if (packageName.isEmpty()) return
        emit(
            context,
            DikcizAutomationEventType.AppLaunched,
            "launcher",
            "launch:$packageName",
            JSONObject()
                .put("packageName", packageName)
                .put("component", component)
                .put("actor", actorLabel),
        )
    }

    fun agentCardPosted(
        context: Context,
        cardId: String,
        kind: String,
        priority: String,
        actorLabel: String,
        expiresAt: Long,
        replaced: Boolean,
    ) {
        emit(
            context,
            DikcizAutomationEventType.AgentCardPosted,
            "agentCards",
            "card:$cardId",
            JSONObject()
                .put("cardId", cardId)
                .put("kind", kind)
                .put("priority", priority)
                .put("actor", actorLabel)
                .put("expiresAt", expiresAt)
                .put("replaced", replaced),
        )
    }

    /**
     * Owner/agent resolution of a card. This is the callback channel:
     * an approval card's approve/decline arrives here (and through
     * agentCardsList state), never as an executed intent from card
     * content.
     */
    fun agentCardAction(
        context: Context,
        cardId: String,
        actionId: String,
        actionKind: String,
        outcome: String,
        actorLabel: String,
    ) {
        emit(
            context,
            DikcizAutomationEventType.AgentCardAction,
            "agentCards",
            "card:$cardId",
            JSONObject()
                .put("cardId", cardId)
                .put("actionId", actionId)
                .put("actionKind", actionKind)
                .put("outcome", outcome)
                .put("actor", actorLabel),
        )
    }

    /** Active layout profile changed. Metadata only: IDs + actor. */
    fun profileChanged(
        context: Context,
        actorLabel: String,
        profileId: String,
    ) {
        emit(
            context,
            DikcizAutomationEventType.ProfileChanged,
            "profiles",
            "profile:$profileId",
            JSONObject()
                .put("profileId", profileId)
                .put("actor", actorLabel),
        )
    }

    /**
     * Active context mode changed. Metadata only: mode ID, actor
     * and reason — never trigger values (SSID/location) or the
     * mode composition.
     */
    fun contextModeChanged(
        context: Context,
        actorLabel: String,
        modeId: String?,
        reason: String,
    ) {
        emit(
            context,
            DikcizAutomationEventType.ContextModeChanged,
            "contextModes",
            "contextMode:${modeId ?: "none"}",
            JSONObject()
                .put("modeId", modeId ?: JSONObject.NULL)
                .put("actor", actorLabel)
                .put("reason", reason),
        )
    }
}
