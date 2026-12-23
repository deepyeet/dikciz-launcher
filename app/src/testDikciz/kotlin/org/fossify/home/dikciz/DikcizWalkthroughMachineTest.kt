package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P4-T4a (NEXT-QUEUE-V3 §9.4): the introduction state
 * table, exhaustively — every state × event pair is
 * pinned, so a T4b screen cannot invent a transition the
 * table does not have. Starter-write placement is the
 * load-bearing invariant: exactly on Start fresh and on
 * Skip before a restore/adopt completes, never over a
 * restored or adopted config.
 */
class DikcizWalkthroughMachineTest {

    private val plenty = WalkthroughContext(installedAppCount = 40)
    private val starter = setOf(WalkthroughEffect.WriteStarter)

    private fun transition(
        state: WalkthroughState,
        event: WalkthroughEvent,
        context: WalkthroughContext = plenty,
    ) = DikcizWalkthroughMachine.transition(state, event, context)

    @Test
    fun welcomeTable() {
        assertEquals(
            WalkthroughTransition(WalkthroughState.Demo, starter),
            transition(WalkthroughState.Welcome, WalkthroughEvent.StartFresh),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Restore),
            transition(WalkthroughState.Welcome, WalkthroughEvent.RestoreBackup),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Adopt),
            transition(WalkthroughState.Welcome, WalkthroughEvent.AdoptFolder),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done, starter),
            transition(WalkthroughState.Welcome, WalkthroughEvent.Skip),
        )
    }

    @Test
    fun demoSkippedBelowFiveInstalledApps() {
        for (count in listOf(0, 1, 4)) {
            assertEquals(
                "count $count",
                WalkthroughTransition(WalkthroughState.Style, starter),
                transition(
                    WalkthroughState.Welcome,
                    WalkthroughEvent.StartFresh,
                    WalkthroughContext(count),
                ),
            )
        }
        assertEquals(
            WalkthroughTransition(WalkthroughState.Demo, starter),
            transition(
                WalkthroughState.Welcome,
                WalkthroughEvent.StartFresh,
                WalkthroughContext(
                    DikcizWalkthroughMachine.MINIMUM_APPS_FOR_DEMO,
                ),
            ),
        )
    }

    @Test
    fun restoreTable() {
        assertEquals(
            WalkthroughTransition(WalkthroughState.Checklist),
            transition(WalkthroughState.Restore, WalkthroughEvent.RestoreDone),
        )
        for (event in listOf(
            WalkthroughEvent.RestoreCancelled,
            WalkthroughEvent.RestoreFailed,
        )) {
            // Nothing written, back to the choice (§9.4).
            assertEquals(
                "$event",
                WalkthroughTransition(WalkthroughState.Welcome),
                transition(WalkthroughState.Restore, event),
            )
        }
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done, starter),
            transition(WalkthroughState.Restore, WalkthroughEvent.Skip),
        )
    }

    @Test
    fun checklistNeverWritesStarterOverRestoredConfig() {
        for (event in listOf(
            WalkthroughEvent.ChecklistDone,
            WalkthroughEvent.Skip,
        )) {
            assertEquals(
                "$event",
                WalkthroughTransition(WalkthroughState.Done),
                transition(WalkthroughState.Checklist, event),
            )
        }
    }

    @Test
    fun adoptTable() {
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done),
            transition(
                WalkthroughState.Adopt,
                WalkthroughEvent.AdoptGrantedValid,
            ),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Welcome),
            transition(
                WalkthroughState.Adopt,
                WalkthroughEvent.AdoptDeniedOrInvalid,
            ),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done, starter),
            transition(WalkthroughState.Adopt, WalkthroughEvent.Skip),
        )
    }

    @Test
    fun demoAndStyleTable() {
        assertEquals(
            WalkthroughTransition(WalkthroughState.Style),
            transition(WalkthroughState.Demo, WalkthroughEvent.DemoDone),
        )
        // Starter already written on Start fresh.
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done),
            transition(WalkthroughState.Demo, WalkthroughEvent.Skip),
        )
        for (event in listOf(
            WalkthroughEvent.StyleDone,
            WalkthroughEvent.Skip,
        )) {
            assertEquals(
                "$event",
                WalkthroughTransition(WalkthroughState.Done),
                transition(WalkthroughState.Style, event),
            )
        }
    }

    /**
     * Every pair not in the tables above is a no-op stay
     * with no effects, and Done is terminal for all events.
     * The applicable set is spelled out here independently
     * of the implementation's when-branches.
     */
    @Test
    fun inapplicableEventsStayWithNoEffects() {
        val applicable = mapOf(
            WalkthroughState.Welcome to setOf(
                WalkthroughEvent.StartFresh,
                WalkthroughEvent.RestoreBackup,
                WalkthroughEvent.AdoptFolder,
                WalkthroughEvent.Skip,
            ),
            WalkthroughState.Restore to setOf(
                WalkthroughEvent.RestoreDone,
                WalkthroughEvent.RestoreCancelled,
                WalkthroughEvent.RestoreFailed,
                WalkthroughEvent.Skip,
            ),
            WalkthroughState.Checklist to setOf(
                WalkthroughEvent.ChecklistDone,
                WalkthroughEvent.Skip,
            ),
            WalkthroughState.Adopt to setOf(
                WalkthroughEvent.AdoptGrantedValid,
                WalkthroughEvent.AdoptDeniedOrInvalid,
                WalkthroughEvent.Skip,
            ),
            WalkthroughState.Demo to setOf(
                WalkthroughEvent.DemoDone,
                WalkthroughEvent.Skip,
            ),
            WalkthroughState.Style to setOf(
                WalkthroughEvent.StyleDone,
                WalkthroughEvent.Skip,
            ),
            WalkthroughState.Done to emptySet(),
        )
        assertEquals(
            WalkthroughState.entries.toSet(),
            applicable.keys,
        )
        var checked = 0
        for ((state, events) in applicable) {
            for (event in WalkthroughEvent.entries) {
                if (event in events) continue
                assertEquals(
                    "$state + $event",
                    WalkthroughTransition(state),
                    transition(state, event),
                )
                checked++
            }
        }
        // 7 states × 12 events, minus the 17 table rows.
        assertEquals(67, checked)
    }

    /**
     * No path writes the starter twice, and no path that
     * completed a restore or adopt writes it at all.
     * Breadth-first over the machine from Welcome, carrying
     * the effect history; bounded because Done is terminal
     * and Restore/Adopt can loop back to Welcome (visited
     * states prune the search, effect count is the state
     * that matters).
     */
    @Test
    fun starterWrittenAtMostOnceOnAnyPath() {
        data class Node(
            val state: WalkthroughState,
            val starterWrites: Int,
            val restoredOrAdopted: Boolean,
        )
        val seen = mutableSetOf<Node>()
        val queue = ArrayDeque<Node>()
        queue += Node(WalkthroughState.Welcome, 0, false)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            if (!seen.add(node)) continue
            assertTrue(
                "starter written ${node.starterWrites} times " +
                    "reaching ${node.state}",
                node.starterWrites <= 1,
            )
            assertTrue(
                "starter written after restore/adopt " +
                    "reaching ${node.state}",
                !node.restoredOrAdopted || node.starterWrites == 0,
            )
            for (event in WalkthroughEvent.entries) {
                val result = transition(node.state, event)
                queue += Node(
                    state = result.next,
                    starterWrites = node.starterWrites +
                        if (
                            WalkthroughEffect.WriteStarter in result.effects
                        ) {
                            1
                        } else {
                            0
                        },
                    restoredOrAdopted = node.restoredOrAdopted ||
                        (node.state == WalkthroughState.Restore &&
                            event == WalkthroughEvent.RestoreDone) ||
                        (node.state == WalkthroughState.Adopt &&
                            event == WalkthroughEvent.AdoptGrantedValid),
                )
            }
        }
        // The search really reached Done both ways.
        assertTrue(seen.any { it.state == WalkthroughState.Done && it.starterWrites == 1 })
        assertTrue(seen.any { it.state == WalkthroughState.Done && it.restoredOrAdopted })
    }

    @Test
    fun persistedValueRoundTripsAndFailsClosed() {
        for (state in WalkthroughState.entries) {
            assertEquals(
                state,
                WalkthroughState.fromPersistedValue(state.persistedValue),
            )
        }
        // Fresh install: no progress recorded yet.
        assertEquals(
            WalkthroughState.Welcome,
            WalkthroughState.fromPersistedValue(null),
        )
        // Unknown (newer build, downgrade): never re-show,
        // never write a starter over an existing home.
        for (value in listOf("", "WELCOME", "future-state")) {
            assertEquals(
                "'$value'",
                WalkthroughState.Done,
                WalkthroughState.fromPersistedValue(value),
            )
        }
    }
}
