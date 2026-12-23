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
 * Skip before a restore/adopt completes, conditional on
 * no config existing, never over a restored, adopted, or
 * pre-existing config — including across process kills
 * between intent, write, and progress (kill-replay and
 * resume-reconcile tests below).
 */
class DikcizWalkthroughMachineTest {

    private val plenty = WalkthroughContext(
        installedAppCount = 40,
        existingConfig = false,
    )
    private val starter = listOf(WalkthroughEffect.WriteStarter)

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
                    WalkthroughContext(count, existingConfig = false),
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
                    existingConfig = false,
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
        // Skip mid-restore cancels/quiesces the in-flight
        // restore before the conditional starter write.
        assertEquals(
            WalkthroughTransition(
                WalkthroughState.Done,
                listOf(
                    WalkthroughEffect.CancelInflightRestore,
                    WalkthroughEffect.WriteStarter,
                ),
            ),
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
            WalkthroughTransition(
                WalkthroughState.Done,
                listOf(
                    WalkthroughEffect.CancelInflightAdopt,
                    WalkthroughEffect.WriteStarter,
                ),
            ),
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
            for (existing in listOf(false, true)) {
                assertEquals(
                    state,
                    WalkthroughState.fromPersistedValue(
                        state.persistedValue,
                        existingConfig = existing,
                    ),
                )
            }
        }
        // Fresh install: no progress, no config yet.
        assertEquals(
            WalkthroughState.Welcome,
            WalkthroughState.fromPersistedValue(
                null,
                existingConfig = false,
            ),
        )
        // Existing user upgrading: absent progress over an
        // existing config is Done, never Welcome over
        // their home (B2).
        assertEquals(
            WalkthroughState.Done,
            WalkthroughState.fromPersistedValue(
                null,
                existingConfig = true,
            ),
        )
        // Unknown (newer build, downgrade): never re-show,
        // never write a starter over an existing home.
        for (value in listOf("", "WELCOME", "future-state")) {
            for (existing in listOf(false, true)) {
                assertEquals(
                    "'$value' existing=$existing",
                    WalkthroughState.Done,
                    WalkthroughState.fromPersistedValue(
                        value,
                        existingConfig = existing,
                    ),
                )
            }
        }
    }

    /**
     * Conditional starter (B1): with a config already
     * present, no transition emits WriteStarter — Start
     * fresh and every Skip advance without overwriting —
     * while cancel effects survive, because an in-flight
     * restore/adopt must still quiesce before Done.
     */
    @Test
    fun existingConfigSuppressesStarterButNotCancel() {
        val existing = WalkthroughContext(
            installedAppCount = 40,
            existingConfig = true,
        )
        for (state in WalkthroughState.entries) {
            for (event in WalkthroughEvent.entries) {
                val result = transition(state, event, existing)
                assertTrue(
                    "$state + $event emitted starter over " +
                        "existing config: ${result.effects}",
                    WalkthroughEffect.WriteStarter !in result.effects,
                )
                assertEquals(
                    "$state + $event intent",
                    null,
                    result.intent,
                )
            }
        }
        assertEquals(
            WalkthroughTransition(
                WalkthroughState.Done,
                listOf(WalkthroughEffect.CancelInflightRestore),
            ),
            transition(
                WalkthroughState.Restore,
                WalkthroughEvent.Skip,
                existing,
            ),
        )
        assertEquals(
            WalkthroughTransition(
                WalkthroughState.Done,
                listOf(WalkthroughEffect.CancelInflightAdopt),
            ),
            transition(
                WalkthroughState.Adopt,
                WalkthroughEvent.Skip,
                existing,
            ),
        )
        // Cancel precedes the write whenever both appear.
        for (state in listOf(
            WalkthroughState.Restore,
            WalkthroughState.Adopt,
        )) {
            val effects = transition(state, WalkthroughEvent.Skip).effects
            assertEquals(2, effects.size)
            assertEquals(WalkthroughEffect.WriteStarter, effects.last())
        }
    }

    @Test
    fun intentRoundTripsAndDerivesFromEffects() {
        for (state in WalkthroughState.entries) {
            val intent = WalkthroughIntent(state)
            assertEquals(
                intent,
                WalkthroughIntent.fromPersistedValue(
                    intent.persistedValue,
                ),
            )
        }
        assertEquals(null, WalkthroughIntent.fromPersistedValue(null))
        for (bad in listOf("", "done", "write-starter:", "write-starter:future")) {
            assertEquals(
                "'$bad'",
                null,
                WalkthroughIntent.fromPersistedValue(bad),
            )
        }
        // Starter transitions carry an intent for their
        // next state; others carry none.
        assertEquals(
            WalkthroughIntent(WalkthroughState.Demo),
            transition(
                WalkthroughState.Welcome,
                WalkthroughEvent.StartFresh,
            ).intent,
        )
        assertEquals(
            WalkthroughIntent(WalkthroughState.Done),
            transition(
                WalkthroughState.Restore,
                WalkthroughEvent.Skip,
            ).intent,
        )
        assertEquals(
            null,
            transition(
                WalkthroughState.Welcome,
                WalkthroughEvent.RestoreBackup,
            ).intent,
        )
    }

    private fun resume(
        progress: String?,
        intent: WalkthroughIntent? = null,
        existingConfig: Boolean,
    ) = DikcizWalkthroughMachine.resume(
        progress,
        intent,
        existingConfig,
    )

    /**
     * Kill-replay (B1): every window between persisting
     * intent, applying the conditional starter write, and
     * persisting progress resumes without losing the
     * starter and without overwriting any config.
     */
    @Test
    fun killReplayAroundStarterWrite() {
        val startFresh = transition(
            WalkthroughState.Welcome,
            WalkthroughEvent.StartFresh,
        )
        // Kill after intent persisted, before the write:
        // replay the conditional write, land in Demo.
        assertEquals(
            WalkthroughTransition(WalkthroughState.Demo, starter),
            resume(
                progress = WalkthroughState.Welcome.persistedValue,
                intent = startFresh.intent,
                existingConfig = false,
            ),
        )
        // Kill after the write, before progress persisted:
        // config (the starter) exists, no second write.
        assertEquals(
            WalkthroughTransition(WalkthroughState.Demo),
            resume(
                progress = WalkthroughState.Welcome.persistedValue,
                intent = startFresh.intent,
                existingConfig = true,
            ),
        )
        // Skip intent, kill before the write: starter is
        // replayed, then Done — never Done with no home.
        val skip = transition(
            WalkthroughState.Welcome,
            WalkthroughEvent.Skip,
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done, starter),
            resume(
                progress = null,
                intent = skip.intent,
                existingConfig = false,
            ),
        )
        // Restore completed in the intent window (config
        // exists): starter suppressed, restored home kept.
        val skipMidRestore = transition(
            WalkthroughState.Restore,
            WalkthroughEvent.Skip,
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done),
            resume(
                progress = WalkthroughState.Restore.persistedValue,
                intent = skipMidRestore.intent,
                existingConfig = true,
            ),
        )
        // Replaying resume itself is idempotent: applying
        // its effects makes the config exist, and the
        // same resume then emits no write.
        val replayed = resume(
            progress = null,
            intent = skip.intent,
            existingConfig = false,
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done),
            resume(
                progress = null,
                intent = replayed.intent,
                existingConfig = true,
            ),
        )
    }

    /**
     * Resume reconcile without intent (B1/B2): a restore
     * or adopt that wrote its config before the kill
     * lands in Checklist/Done, so no Skip can write the
     * starter over it; absent progress over an existing
     * config is Done; states implying a config that is
     * gone restart at Welcome.
     */
    @Test
    fun resumeReconcilesProgressWithConfigFact() {
        fun persisted(state: WalkthroughState) = state.persistedValue
        // Existing user / starter already written.
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done),
            resume(null, existingConfig = true),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Welcome),
            resume(null, existingConfig = false),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done),
            resume(
                persisted(WalkthroughState.Welcome),
                existingConfig = true,
            ),
        )
        // Restore wrote, Checklist never persisted.
        assertEquals(
            WalkthroughTransition(WalkthroughState.Checklist),
            resume(
                persisted(WalkthroughState.Restore),
                existingConfig = true,
            ),
        )
        // Adopt wrote, Done never persisted.
        assertEquals(
            WalkthroughTransition(WalkthroughState.Done),
            resume(
                persisted(WalkthroughState.Adopt),
                existingConfig = true,
            ),
        )
        // In-flight work died with the process, no config:
        // resume re-prompts in the same state.
        assertEquals(
            WalkthroughTransition(WalkthroughState.Restore),
            resume(
                persisted(WalkthroughState.Restore),
                existingConfig = false,
            ),
        )
        assertEquals(
            WalkthroughTransition(WalkthroughState.Adopt),
            resume(
                persisted(WalkthroughState.Adopt),
                existingConfig = false,
            ),
        )
        // Config the state implies is gone: restart the
        // choice rather than finish over nothing.
        for (state in listOf(
            WalkthroughState.Checklist,
            WalkthroughState.Demo,
            WalkthroughState.Style,
        )) {
            assertEquals(
                "$state",
                WalkthroughTransition(WalkthroughState.Welcome),
                resume(persisted(state), existingConfig = false),
            )
            assertEquals(
                "$state existing",
                WalkthroughTransition(state),
                resume(persisted(state), existingConfig = true),
            )
        }
        // Done stays Done either way; unknown progress
        // fails closed to Done with no starter replay.
        for (existing in listOf(false, true)) {
            assertEquals(
                WalkthroughTransition(WalkthroughState.Done),
                resume(
                    persisted(WalkthroughState.Done),
                    existingConfig = existing,
                ),
            )
            assertEquals(
                WalkthroughTransition(WalkthroughState.Done),
                resume("future-state", existingConfig = existing),
            )
        }
    }
}
