package org.fossify.home.dikciz

import android.content.Context
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject

/**
 * Demand-tiered arming for the accessibility service (0.51.0).
 *
 * Android delivers every event type the service asks for, on the
 * main thread, whether or not anything can receive it. Asking for
 * `typeWindowContentChanged` unconditionally made an enabled-but-
 * unused accessibility service a system-wide lag source: every
 * scroll, animation and text change in every app produced a main-
 * thread callback, a JSON document and an event-bus dispatch that
 * no consumer was subscribed to.
 *
 * The service therefore asks Android only for what a deliverable
 * consumer currently needs:
 *
 * - [DikcizAccessibilityTier.Idle]: no event types at all. The
 *   service stays enabled for on-demand snapshot/gesture/screenshot
 *   commands, which never needed the event stream. This is the XML
 *   default, so a fresh enable is idle until demand is proven.
 * - [DikcizAccessibilityTier.Transitions]: window-state and
 *   windows-changed only. Armed by consumers that observe window
 *   transitions but never asked for content churn: a deliverable
 *   remote WebSocket client, a journal long-poll wait lease, or an
 *   activated app state machine with an `accessibilityWindow`
 *   transition.
 * - [DikcizAccessibilityTier.Content]: transitions plus window-
 *   content-changed, coalesced per window. Armed only by an
 *   explicit local subscription that would actually receive the
 *   event (script, HTML widget, custom app), or an activated state
 *   machine whose transition match explicitly names the content-
 *   changed event type.
 *
 * The phone-only privileged gate overrides everything: gate off (or
 * corrupt) is always Idle, matching the source-side dispatch rule
 * that a closed gate dispatches nothing.
 *
 * Deliverability mirrors delivery. A subscription that delivery
 * would reject — disabled script/widget/app, disabled or
 * capability-less policy, inactive activation pin, dormant-holder
 * suspension — arms nothing. Counting it would keep the flood
 * running for a consumer that can never see an event.
 */

// AccessibilityEvent type values, duplicated as literals so the
// resolver and coalescer stay pure and unit-testable without the
// Android stub jar. They are platform constants and never change:
// TYPE_WINDOW_STATE_CHANGED, TYPE_WINDOWS_CHANGED and
// TYPE_WINDOW_CONTENT_CHANGED respectively.
internal const val DIKCIZ_EVENT_WINDOW_STATE_CHANGED = 32
internal const val DIKCIZ_EVENT_WINDOWS_CHANGED = 4_194_304
internal const val DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED = 2_048

internal enum class DikcizAccessibilityTier(
    val persistedValue: String,
    val eventTypes: Int,
    val notificationTimeoutMilliseconds: Long,
) {
    Idle("idle", 0, 1_000L),
    Transitions(
        "transitions",
        DIKCIZ_EVENT_WINDOW_STATE_CHANGED or DIKCIZ_EVENT_WINDOWS_CHANGED,
        500L,
    ),
    Content(
        "content",
        DIKCIZ_EVENT_WINDOW_STATE_CHANGED or DIKCIZ_EVENT_WINDOWS_CHANGED or
            DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED,
        500L,
    ),
}

/** One deliverable local subscription arming the content tier. */
internal data class DikcizAccessibilityLocalDemand(
    /** "script", "htmlWidget" or "customApp". */
    val source: String,
    val minimumIntervalMilliseconds: Long,
)

/** Demand inputs, already filtered to deliverable consumers. */
internal data class DikcizAccessibilityDemandInputs(
    val gateEnabled: Boolean,
    val remoteClients: Int = 0,
    val journalWaits: Int = 0,
    val stateMachineTransitions: Int = 0,
    val stateMachineContent: Int = 0,
    val localSubscriptions: List<DikcizAccessibilityLocalDemand> = emptyList(),
)

internal data class DikcizAccessibilityDemandResolution(
    val tier: DikcizAccessibilityTier,
    /** Per-window content coalescing interval; content tier only. */
    val coalesceMilliseconds: Long,
    val inputs: DikcizAccessibilityDemandInputs,
) {
    val eventTypes: Int get() = tier.eventTypes
    val notificationTimeoutMilliseconds: Long
        get() = tier.notificationTimeoutMilliseconds
}

internal object DikcizAccessibilityDemand {
    /**
     * Floor for content coalescing. A subscriber asking for a
     * shorter minimum interval still gets at most one content
     * event per window per second from the source; its own
     * delivery throttle applies on top.
     */
    const val MINIMUM_COALESCE_MILLISECONDS = 1_000L

    /** What one coordinator sync does, decided before any load. */
    internal enum class SyncAction {
        /** Gate off: force Idle without touching configuration. */
        ForceIdle,

        /** Gate on but configuration unavailable: keep previous. */
        KeepPrevious,

        /** Gate on and configuration available: resolve demand. */
        Resolve,
    }

    /**
     * Gate state decides first: a closed gate forces Idle even
     * when the configuration tree cannot be loaded, so a load
     * failure can never leave a previously armed tier running
     * behind a closed gate. [configurationAvailable] is null
     * when the load has not been attempted yet.
     */
    fun syncAction(
        gateEnabled: Boolean,
        configurationAvailable: Boolean?,
    ): SyncAction = when {
        !gateEnabled -> SyncAction.ForceIdle
        configurationAvailable == false -> SyncAction.KeepPrevious
        else -> SyncAction.Resolve
    }

    fun resolve(
        inputs: DikcizAccessibilityDemandInputs,
    ): DikcizAccessibilityDemandResolution {
        if (!inputs.gateEnabled) {
            return DikcizAccessibilityDemandResolution(
                DikcizAccessibilityTier.Idle,
                MINIMUM_COALESCE_MILLISECONDS,
                inputs,
            )
        }
        val tier = when {
            inputs.localSubscriptions.isNotEmpty() ||
                inputs.stateMachineContent > 0 ->
                DikcizAccessibilityTier.Content
            inputs.remoteClients > 0 || inputs.journalWaits > 0 ||
                inputs.stateMachineTransitions > 0 ->
                DikcizAccessibilityTier.Transitions
            else -> DikcizAccessibilityTier.Idle
        }
        // The fastest local subscriber sets the source coalescing
        // interval, floored at one second. A content-tier state
        // machine has no interval of its own and gets the floor.
        val fastest = inputs.localSubscriptions
            .minOfOrNull { it.minimumIntervalMilliseconds }
        val coalesce = maxOf(
            MINIMUM_COALESCE_MILLISECONDS,
            fastest ?: MINIMUM_COALESCE_MILLISECONDS,
        )
        return DikcizAccessibilityDemandResolution(tier, coalesce, inputs)
    }

    /**
     * Tier one activated state-machine transition arms, or null
     * when it arms nothing. Only `accessibilityWindow` transitions
     * consume this source. A match naming the content-changed
     * event type is an explicit content request; a match naming a
     * transition type, or no event-type match at all, is served by
     * the transitions tier. A match naming any other event type
     * can never fire from this source, so it arms nothing.
     */
    fun stateMachineTier(
        eventName: String,
        matchEventType: Int?,
    ): DikcizAccessibilityTier? {
        if (eventName !=
            DikcizAutomationEventType.AccessibilityWindow.persistedValue
        ) {
            return null
        }
        return when (matchEventType) {
            null,
            DIKCIZ_EVENT_WINDOW_STATE_CHANGED,
            DIKCIZ_EVENT_WINDOWS_CHANGED,
            -> DikcizAccessibilityTier.Transitions
            DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED ->
                DikcizAccessibilityTier.Content
            else -> null
        }
    }
}

/**
 * Latest-per-window trailing coalescer for content-changed events.
 * The first content event for a window publishes immediately;
 * further events inside the interval replace the pending one and
 * publish once, trailing, when the interval expires. A window
 * transition cancels the pending content event for that window
 * (the transition itself is the newer fact). Pure and clock-
 * injected for tests; the service owns scheduling.
 */
internal class DikcizAccessibilityContentCoalescer<T>(
    private val maximumWindows: Int = MAXIMUM_WINDOWS,
) {
    internal sealed interface Decision<out T> {
        /** Publish [event] now. [evictedKey]'s pending event died. */
        data class Publish<T>(
            val event: T,
            val evictedKey: String? = null,
        ) : Decision<T>

        /** Trailing publish due in [delayMilliseconds]. */
        data class Schedule(val delayMilliseconds: Long) : Decision<Nothing>

        /** Replaced the pending event; a trailing publish is set. */
        data object Coalesced : Decision<Nothing>
    }

    private class Window<T>(
        var lastPublishedMilliseconds: Long,
        var pending: T? = null,
    )

    private val windows = linkedMapOf<String, Window<T>>()

    val pendingCount: Int get() = windows.values.count { it.pending != null }

    fun offer(
        key: String,
        event: T,
        nowMilliseconds: Long,
        intervalMilliseconds: Long,
    ): Decision<T> {
        val window = windows[key]
        if (window == null) {
            var evictedKey: String? = null
            if (windows.size >= maximumWindows) {
                evictedKey = windows.keys.first()
                windows.remove(evictedKey)
            }
            windows[key] = Window(nowMilliseconds)
            return Decision.Publish(event, evictedKey)
        }
        if (window.pending != null) {
            window.pending = event
            return Decision.Coalesced
        }
        val elapsed = nowMilliseconds - window.lastPublishedMilliseconds
        if (elapsed >= intervalMilliseconds) {
            window.lastPublishedMilliseconds = nowMilliseconds
            return Decision.Publish(event)
        }
        window.pending = event
        return Decision.Schedule(intervalMilliseconds - elapsed)
    }

    /**
     * Takes the trailing event for [key] when its schedule fires,
     * stamping the publish time. Null when it was cancelled.
     */
    fun takeDue(key: String, nowMilliseconds: Long): T? {
        val window = windows[key] ?: return null
        val pending = window.pending ?: return null
        window.pending = null
        window.lastPublishedMilliseconds = nowMilliseconds
        return pending
    }

    /** Window transition: pending content for [key] is superseded. */
    fun cancel(key: String) {
        windows.remove(key)
    }

    fun clear() {
        windows.clear()
    }

    private companion object {
        const val MAXIMUM_WINDOWS = 32
    }
}

/**
 * Gathers deliverable demand from every consumer family and applies
 * the resolved tier to the accessibility service. Sync points:
 * home configuration sync (before safe-mode early returns), custom-
 * app subscription publish, privileged gate toggle, WebSocket
 * connect/disconnect, journal wait lease acquire/release, state-
 * machine save/activate/delete, and service connect.
 *
 * Synchronous [sync] does disk work (configuration, machine
 * definitions, custom-app bundles) and belongs on worker threads.
 * Main-thread and hot-path callers use [syncAsync], which coalesces
 * queued syncs on one worker; the queued run reads the latest
 * state, so dropping a duplicate sync loses nothing. A
 * configuration load failure keeps the previous resolution whole
 * while the gate is on: a transient unreadable tree must not
 * disarm (or arm) the service on a guess. Gate off is decided
 * before the load and always forces Idle, load failure or not.
 */
internal object DikcizAccessibilityDemandCoordinator {
    private val syncLock = Any()
    private val journalWaits = AtomicInteger(0)
    private val asyncPending = AtomicBoolean(false)
    private val asyncExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dikciz-accessibility-demand").apply {
            isDaemon = true
        }
    }

    @Volatile
    private var resolution: DikcizAccessibilityDemandResolution =
        DikcizAccessibilityDemand.resolve(
            DikcizAccessibilityDemandInputs(gateEnabled = false),
        )

    @Volatile
    private var lastTierChangeAtMilliseconds: Long = 0L

    @Volatile
    private var safeMode: Boolean = false

    /**
     * Deliverable remote-client count, registered by the home
     * activity that owns the control plane. Null (no activity, no
     * listener) means no remote demand.
     */
    @Volatile
    var remoteDemandProvider: (() -> Int)? = null

    fun currentResolution(): DikcizAccessibilityDemandResolution = resolution

    fun setSafeMode(value: Boolean) {
        safeMode = value
    }

    fun syncAsync(context: Context) {
        val applicationContext = context.applicationContext
        if (!asyncPending.compareAndSet(false, true)) return
        asyncExecutor.execute {
            asyncPending.set(false)
            runCatching { sync(applicationContext) }
        }
    }

    /**
     * Recomputes demand and applies any tier change. With
     * [configuration] supplied (home sync path) the configuration
     * is not re-read; without it the tree is loaded and a load
     * failure keeps the previous resolution.
     */
    fun sync(
        context: Context,
        configuration: HomeConfiguration? = null,
    ) {
        val applicationContext = context.applicationContext
        synchronized(syncLock) {
            DikcizPrivileged.attach(applicationContext)
            val gateEnabled = DikcizPrivileged.gateEnabled(
                DikcizPrivileged.FEATURE_ACCESSIBILITY,
            )
            // Gate off forces Idle before any configuration load:
            // a load failure must not keep a previously armed tier
            // alive behind a closed gate. Previous demand inputs
            // are kept for diagnostics; only the gate flips.
            if (DikcizAccessibilityDemand.syncAction(
                    gateEnabled, configurationAvailable = null,
                ) == DikcizAccessibilityDemand.SyncAction.ForceIdle
            ) {
                applyResolution(
                    DikcizAccessibilityDemand.resolve(
                        resolution.inputs.copy(gateEnabled = false),
                    ),
                )
                return
            }
            val config = configuration ?: loadConfiguration(applicationContext)
                ?: return
            val local = if (safeMode) {
                // Placed/subscribed content does not run in safe
                // mode; remote and journal consumers still can.
                emptyList()
            } else {
                scriptDemand(applicationContext, config) +
                    htmlDemand(applicationContext, config) +
                    customAppDemand(applicationContext)
            }
            val machines = if (safeMode) {
                0 to 0
            } else {
                runCatching {
                    DikcizPlaybookCommands.accessibilityMachineDemand(
                        applicationContext,
                    )
                }.getOrDefault(0 to 0)
            }
            val remote = runCatching {
                remoteDemandProvider?.invoke() ?: 0
            }.getOrDefault(resolution.inputs.remoteClients)
            val next = DikcizAccessibilityDemand.resolve(
                DikcizAccessibilityDemandInputs(
                    gateEnabled = gateEnabled,
                    remoteClients = remote,
                    journalWaits = journalWaits.get(),
                    stateMachineTransitions = machines.first,
                    stateMachineContent = machines.second,
                    localSubscriptions = local,
                ),
            )
            applyResolution(next)
        }
    }

    /** Caller holds [syncLock]. */
    private fun applyResolution(next: DikcizAccessibilityDemandResolution) {
        val previous = resolution
        resolution = next
        if (next.tier != previous.tier) {
            lastTierChangeAtMilliseconds = System.currentTimeMillis()
        }
        DikcizAccessibilityAutomation.applyDemand(next)
    }

    private fun loadConfiguration(context: Context): HomeConfiguration? {
        val store = HomeConfigStore(context)
        if (!store.hasSharedStorageAccess()) return null
        return try {
            store.loadOrCreate()
        } catch (_: HomeConfigException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    /**
     * Script demand mirrors `dispatchToScript`: automation and
     * script enabled, policy enabled with the accessibility
     * capability, activation pin current, and the script holder
     * not dormant-suspended.
     */
    private fun scriptDemand(
        context: Context,
        configuration: HomeConfiguration,
    ): List<DikcizAccessibilityLocalDemand> {
        val demand = mutableListOf<DikcizAccessibilityLocalDemand>()
        for (automationScript in configuration.automation.scripts) {
            if (!automationScript.enabled) continue
            val subscriptions = automationScript.subscriptions.filter {
                it.event ==
                    DikcizAutomationEventType.AccessibilityWindow
            }
            if (subscriptions.isEmpty()) continue
            val script = configuration.scripts.firstOrNull {
                it.id == automationScript.scriptID
            }
            if (script == null || !script.enabled) continue
            val policy = configuration.automation
                .policy(automationScript.policyID)
                ?.takeIf { it.enabled }
                ?: continue
            if (DikcizAutomationCapability.Accessibility !in
                policy.capabilities
            ) {
                continue
            }
            if (!DikcizActivationPins.isScriptActive(
                    context, configuration, script.id,
                )
            ) {
                continue
            }
            val actor = DikcizActor.script(
                script.id,
                policy.actions
                    .map { it.persistedValue }
                    .toSet(),
            )
            if (!DikcizPrivileged.accessibilityAllowed(actor)) continue
            subscriptions.forEach { subscription ->
                demand += DikcizAccessibilityLocalDemand(
                    source = "script",
                    minimumIntervalMilliseconds =
                        subscription.minimumIntervalMilliseconds,
                )
            }
        }
        return demand
    }

    /**
     * HTML widget demand mirrors placed-content delivery: widget
     * enabled, activation pin current (or bundled grandfathering,
     * which never carries an accessibility subscription), and the
     * placed-content actor passes the gate/dormant check.
     */
    private fun htmlDemand(
        context: Context,
        configuration: HomeConfiguration,
    ): List<DikcizAccessibilityLocalDemand> {
        val widgetActor = DikcizActor(DikcizActorKind.HtmlWidget, "placed")
        if (!DikcizPrivileged.accessibilityAllowed(widgetActor)) {
            return emptyList()
        }
        val demand = mutableListOf<DikcizAccessibilityLocalDemand>()
        for (page in configuration.pages) {
            for (widget in page.widgets) {
                if (widget !is HtmlHomeWidget || !widget.enabled) continue
                val subscriptions = widget.eventSubscriptions.filter {
                    it.event ==
                        DikcizAutomationEventType.AccessibilityWindow
                }
                if (subscriptions.isEmpty()) continue
                if (!DikcizActivationPins.isWidgetActive(context, widget)) {
                    continue
                }
                subscriptions.forEach { subscription ->
                    demand += DikcizAccessibilityLocalDemand(
                        source = "htmlWidget",
                        minimumIntervalMilliseconds =
                            subscription.minimumIntervalMilliseconds,
                    )
                }
            }
        }
        return demand
    }

    private fun customAppDemand(
        context: Context,
    ): List<DikcizAccessibilityLocalDemand> =
        runCatching {
            DikcizCustomApps.accessibilityDemand(context)
        }.getOrDefault(emptyList()).map { interval ->
            DikcizAccessibilityLocalDemand("customApp", interval)
        }

    /**
     * Arms the transitions tier for one journal long-poll wait and
     * returns the release. The lease is counted before the sync so
     * the wait never starts against an idle service, and released
     * exactly once.
     */
    fun acquireJournalWait(context: Context): () -> Unit {
        val applicationContext = context.applicationContext
        journalWaits.incrementAndGet()
        runCatching { sync(applicationContext) }
        val released = AtomicBoolean(false)
        return {
            if (released.compareAndSet(false, true)) {
                journalWaits.decrementAndGet()
                syncAsync(applicationContext)
            }
        }
    }

    /** Diagnostics document: tier, demand by source, counters. */
    fun diagnostics(): JSONObject {
        val current = resolution
        val inputs = current.inputs
        val localBySource = inputs.localSubscriptions
            .groupingBy { it.source }
            .eachCount()
        return JSONObject()
            .put("tier", current.tier.persistedValue)
            .put("gateEnabled", inputs.gateEnabled)
            .put("eventTypes", current.eventTypes)
            .put(
                "notificationTimeoutMilliseconds",
                current.notificationTimeoutMilliseconds,
            )
            .put("coalesceMilliseconds", current.coalesceMilliseconds)
            .put("lastTierChangeAt", lastTierChangeAtMilliseconds)
            .put(
                "demand",
                JSONObject()
                    .put("remoteClients", inputs.remoteClients)
                    .put("journalWaits", inputs.journalWaits)
                    .put(
                        "stateMachineTransitions",
                        inputs.stateMachineTransitions,
                    )
                    .put("stateMachineContent", inputs.stateMachineContent)
                    .put("scripts", localBySource["script"] ?: 0)
                    .put("htmlWidgets", localBySource["htmlWidget"] ?: 0)
                    .put("customApps", localBySource["customApp"] ?: 0),
            )
            .put("events", DikcizAccessibilityAutomation.eventCounters())
    }
}
