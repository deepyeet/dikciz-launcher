package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Demand-tiered accessibility arming contract: idle by default,
 * transitions for remote/journal/state-machine observers, content
 * only for explicit deliverable local subscriptions, gate off
 * always idle, and the per-window trailing coalescer.
 */
class DikcizAccessibilityDemandTest {
    private fun inputs(
        gate: Boolean = true,
        remote: Int = 0,
        journal: Int = 0,
        machineTransitions: Int = 0,
        machineContent: Int = 0,
        local: List<DikcizAccessibilityLocalDemand> = emptyList(),
    ) = DikcizAccessibilityDemandInputs(
        gateEnabled = gate,
        remoteClients = remote,
        journalWaits = journal,
        stateMachineTransitions = machineTransitions,
        stateMachineContent = machineContent,
        localSubscriptions = local,
    )

    private fun local(source: String, interval: Long) =
        DikcizAccessibilityLocalDemand(source, interval)

    // ---- tier matrix ---------------------------------------------

    @Test
    fun noDemandIsIdleWithNoEventTypes() {
        val resolution = DikcizAccessibilityDemand.resolve(inputs())
        assertEquals(DikcizAccessibilityTier.Idle, resolution.tier)
        assertEquals(0, resolution.eventTypes)
        assertEquals(1_000L, resolution.notificationTimeoutMilliseconds)
    }

    @Test
    fun gateOffIsIdleEvenWithEveryDemand() {
        val resolution = DikcizAccessibilityDemand.resolve(
            inputs(
                gate = false,
                remote = 2,
                journal = 1,
                machineTransitions = 1,
                machineContent = 1,
                local = listOf(local("script", 0)),
            ),
        )
        assertEquals(DikcizAccessibilityTier.Idle, resolution.tier)
        assertEquals(0, resolution.eventTypes)
    }

    @Test
    fun gateOffForcesIdleBeforeConfigurationLoad() {
        // Decided before the load is attempted (null), and a
        // failed load (false) cannot keep a previous tier alive
        // behind a closed gate.
        assertEquals(
            DikcizAccessibilityDemand.SyncAction.ForceIdle,
            DikcizAccessibilityDemand.syncAction(
                gateEnabled = false, configurationAvailable = null,
            ),
        )
        assertEquals(
            DikcizAccessibilityDemand.SyncAction.ForceIdle,
            DikcizAccessibilityDemand.syncAction(
                gateEnabled = false, configurationAvailable = false,
            ),
        )
        // Gate on: a failed load keeps the previous resolution,
        // an available configuration resolves fresh demand.
        assertEquals(
            DikcizAccessibilityDemand.SyncAction.KeepPrevious,
            DikcizAccessibilityDemand.syncAction(
                gateEnabled = true, configurationAvailable = false,
            ),
        )
        assertEquals(
            DikcizAccessibilityDemand.SyncAction.Resolve,
            DikcizAccessibilityDemand.syncAction(
                gateEnabled = true, configurationAvailable = true,
            ),
        )
    }

    @Test
    fun remoteJournalAndMachineArmTransitionsOnly() {
        for (demand in listOf(
            inputs(remote = 1),
            inputs(journal = 1),
            inputs(machineTransitions = 1),
            inputs(remote = 1, journal = 2, machineTransitions = 3),
        )) {
            val resolution = DikcizAccessibilityDemand.resolve(demand)
            assertEquals(
                DikcizAccessibilityTier.Transitions, resolution.tier,
            )
            assertEquals(
                DIKCIZ_EVENT_WINDOW_STATE_CHANGED or
                    DIKCIZ_EVENT_WINDOWS_CHANGED,
                resolution.eventTypes,
            )
            assertEquals(
                0,
                resolution.eventTypes and
                    DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED,
            )
            assertEquals(
                500L, resolution.notificationTimeoutMilliseconds,
            )
        }
    }

    @Test
    fun localSubscriptionArmsContent() {
        for (source in listOf("script", "htmlWidget", "customApp")) {
            val resolution = DikcizAccessibilityDemand.resolve(
                inputs(local = listOf(local(source, 5_000))),
            )
            assertEquals(DikcizAccessibilityTier.Content, resolution.tier)
            assertTrue(
                resolution.eventTypes and
                    DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED != 0,
            )
            assertEquals(500L, resolution.notificationTimeoutMilliseconds)
        }
    }

    @Test
    fun machineContentArmsContentWithoutLocalSubscription() {
        val resolution = DikcizAccessibilityDemand.resolve(
            inputs(machineContent = 1),
        )
        assertEquals(DikcizAccessibilityTier.Content, resolution.tier)
        assertEquals(1_000L, resolution.coalesceMilliseconds)
    }

    @Test
    fun contentWinsOverTransitions() {
        val resolution = DikcizAccessibilityDemand.resolve(
            inputs(remote = 1, local = listOf(local("script", 2_000))),
        )
        assertEquals(DikcizAccessibilityTier.Content, resolution.tier)
    }

    // ---- coalesce interval ---------------------------------------

    @Test
    fun coalesceIsFastestSubscriberFlooredAtOneSecond() {
        assertEquals(
            1_000L,
            DikcizAccessibilityDemand.resolve(
                inputs(local = listOf(local("script", 0))),
            ).coalesceMilliseconds,
        )
        assertEquals(
            1_000L,
            DikcizAccessibilityDemand.resolve(
                inputs(
                    local = listOf(
                        local("script", 250),
                        local("htmlWidget", 5_000),
                    ),
                ),
            ).coalesceMilliseconds,
        )
        assertEquals(
            5_000L,
            DikcizAccessibilityDemand.resolve(
                inputs(
                    local = listOf(
                        local("script", 30_000),
                        local("customApp", 5_000),
                    ),
                ),
            ).coalesceMilliseconds,
        )
    }

    // ---- state machine classification ----------------------------

    @Test
    fun stateMachineTierMapping() {
        assertEquals(
            DikcizAccessibilityTier.Transitions,
            DikcizAccessibilityDemand.stateMachineTier(
                "accessibilityWindow", null,
            ),
        )
        assertEquals(
            DikcizAccessibilityTier.Transitions,
            DikcizAccessibilityDemand.stateMachineTier(
                "accessibilityWindow",
                DIKCIZ_EVENT_WINDOW_STATE_CHANGED,
            ),
        )
        assertEquals(
            DikcizAccessibilityTier.Transitions,
            DikcizAccessibilityDemand.stateMachineTier(
                "accessibilityWindow", DIKCIZ_EVENT_WINDOWS_CHANGED,
            ),
        )
        assertEquals(
            DikcizAccessibilityTier.Content,
            DikcizAccessibilityDemand.stateMachineTier(
                "accessibilityWindow",
                DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED,
            ),
        )
        // A match on an event type this source never publishes can
        // never fire, so it arms nothing.
        assertNull(
            DikcizAccessibilityDemand.stateMachineTier(
                "accessibilityWindow", 1,
            ),
        )
        assertNull(
            DikcizAccessibilityDemand.stateMachineTier("screen", null),
        )
    }

    @Test
    fun eventTypeConstantsMatchPlatformValues() {
        // AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED etc. The
        // literals keep the resolver pure; pin them here.
        assertEquals(32, DIKCIZ_EVENT_WINDOW_STATE_CHANGED)
        assertEquals(4_194_304, DIKCIZ_EVENT_WINDOWS_CHANGED)
        assertEquals(2_048, DIKCIZ_EVENT_WINDOW_CONTENT_CHANGED)
    }

    // ---- coalescer ------------------------------------------------

    @Test
    fun coalescerPublishesFirstThenTrailingLatest() {
        val coalescer = DikcizAccessibilityContentCoalescer<String>()
        val first = coalescer.offer("pkg:1", "a", 0, 1_000)
        assertTrue(
            first is
                DikcizAccessibilityContentCoalescer.Decision.Publish,
        )
        val second = coalescer.offer("pkg:1", "b", 100, 1_000)
        assertTrue(
            second is
                DikcizAccessibilityContentCoalescer.Decision.Schedule,
        )
        assertEquals(
            900L,
            (second as
                DikcizAccessibilityContentCoalescer.Decision.Schedule)
                .delayMilliseconds,
        )
        // Latest wins; still one trailing publish.
        val third = coalescer.offer("pkg:1", "c", 400, 1_000)
        assertTrue(
            third is
                DikcizAccessibilityContentCoalescer.Decision.Coalesced,
        )
        assertEquals(1, coalescer.pendingCount)
        assertEquals("c", coalescer.takeDue("pkg:1", 1_000))
        assertNull(coalescer.takeDue("pkg:1", 1_000))
        assertEquals(0, coalescer.pendingCount)
    }

    @Test
    fun coalescerPublishesImmediatelyAfterInterval() {
        val coalescer = DikcizAccessibilityContentCoalescer<String>()
        coalescer.offer("pkg:1", "a", 0, 1_000)
        val decision = coalescer.offer("pkg:1", "b", 1_000, 1_000)
        assertTrue(
            decision is
                DikcizAccessibilityContentCoalescer.Decision.Publish,
        )
        assertEquals(
            "b",
            (decision as
                DikcizAccessibilityContentCoalescer.Decision.Publish)
                .event,
        )
    }

    @Test
    fun coalescerWindowsAreIndependent() {
        val coalescer = DikcizAccessibilityContentCoalescer<String>()
        coalescer.offer("pkg:1", "a", 0, 1_000)
        val other = coalescer.offer("pkg:2", "b", 10, 1_000)
        assertTrue(
            other is
                DikcizAccessibilityContentCoalescer.Decision.Publish,
        )
        coalescer.offer("pkg:1", "c", 10, 1_000)
        assertEquals("c", coalescer.takeDue("pkg:1", 1_000))
        assertNull(coalescer.takeDue("pkg:2", 1_000))
    }

    @Test
    fun windowTransitionCancelsPendingContent() {
        val coalescer = DikcizAccessibilityContentCoalescer<String>()
        coalescer.offer("pkg:1", "a", 0, 1_000)
        coalescer.offer("pkg:1", "b", 100, 1_000)
        coalescer.cancel("pkg:1")
        assertNull(coalescer.takeDue("pkg:1", 1_000))
        // After a transition the next content event is a first
        // event again and publishes immediately.
        val decision = coalescer.offer("pkg:1", "c", 200, 1_000)
        assertTrue(
            decision is
                DikcizAccessibilityContentCoalescer.Decision.Publish,
        )
    }

    @Test
    fun coalescerEvictsEldestWindowBeyondCap() {
        val coalescer =
            DikcizAccessibilityContentCoalescer<String>(maximumWindows = 2)
        coalescer.offer("pkg:1", "a", 0, 1_000)
        coalescer.offer("pkg:1", "b", 100, 1_000)
        coalescer.offer("pkg:2", "c", 100, 1_000)
        val decision = coalescer.offer("pkg:3", "d", 100, 1_000)
        assertTrue(
            decision is
                DikcizAccessibilityContentCoalescer.Decision.Publish,
        )
        assertEquals(
            "pkg:1",
            (decision as
                DikcizAccessibilityContentCoalescer.Decision.Publish)
                .evictedKey,
        )
        assertNull(coalescer.takeDue("pkg:1", 1_000))
    }

    @Test
    fun coalescerClearDropsEverything() {
        val coalescer = DikcizAccessibilityContentCoalescer<String>()
        coalescer.offer("pkg:1", "a", 0, 1_000)
        coalescer.offer("pkg:1", "b", 100, 1_000)
        coalescer.clear()
        assertEquals(0, coalescer.pendingCount)
        assertNull(coalescer.takeDue("pkg:1", 1_000))
    }
}
