package org.fossify.home.dikciz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3b-T1 cutover machine: the three arms of the first-run
 * choice, grant-before-check ordering, live-owner blocking,
 * explicit takeover, Private -> Power switch, per-write lock
 * loss, and an exhaustive state x event sweep asserting the
 * seeding / checking / writing invariants from every state.
 */
class HomeCutoverMachineTest {

    private fun go(
        state: HomeCutoverState,
        event: HomeCutoverEvent,
    ) = HomeCutoverMachine.transition(state, event)

    private val undecided = HomeCutoverState.Undecided

    // -- First-run arms ---------------------------------------------

    @Test
    fun startFreshSeedsPrivate() {
        val result = go(undecided, HomeCutoverEvent.ChooseStartFresh)
        assertEquals(HomeCutoverState.ActivePrivate, result.state)
        assertEquals(
            listOf(HomeCutoverEffect.SeedStarterPrivate),
            result.effects,
        )
    }

    @Test
    fun restoreArmRecordsPrivateOnlyOnSuccess() {
        val picker = go(undecided, HomeCutoverEvent.ChooseRestore)
        assertEquals(HomeCutoverState.RestorePicker, picker.state)
        assertEquals(
            listOf(HomeCutoverEffect.LaunchRestorePicker),
            picker.effects,
        )
        val done = go(
            picker.state,
            HomeCutoverEvent.RestoreSucceeded,
        )
        assertEquals(HomeCutoverState.ActivePrivate, done.state)
        assertEquals(
            listOf(HomeCutoverEffect.RecordPrivateMode),
            done.effects,
        )
        for (event in listOf(
            HomeCutoverEvent.RestoreFailed,
            HomeCutoverEvent.RestoreCancelled,
        )) {
            val back = go(picker.state, event)
            assertEquals(undecided, back.state)
            assertTrue(back.effects.isEmpty())
        }
    }

    @Test
    fun adoptArmChecksOnlyAfterGrant() {
        val awaiting = go(undecided, HomeCutoverEvent.ChooseAdopt)
        assertEquals(
            HomeCutoverState.AwaitingGrant(CutoverPurpose.Adopt),
            awaiting.state,
        )
        assertEquals(
            listOf(HomeCutoverEffect.RequestAllFilesGrant),
            awaiting.effects,
        )
        // A tree observation arriving before the grant (which a
        // correct caller never produces) changes nothing.
        val early = go(
            awaiting.state,
            HomeCutoverEvent.SharedTreeObserved(
                SharedTreeState.Present,
                OwnerLockState.Absent,
            ),
        )
        assertEquals(awaiting.state, early.state)
        assertTrue(early.effects.isEmpty())

        val checking = go(
            awaiting.state,
            HomeCutoverEvent.GrantGranted,
        )
        assertEquals(
            HomeCutoverState.CheckingSharedTree(
                CutoverPurpose.Adopt,
            ),
            checking.state,
        )
        assertEquals(
            listOf(HomeCutoverEffect.CheckSharedTree),
            checking.effects,
        )
        val denied = go(
            awaiting.state,
            HomeCutoverEvent.GrantDenied,
        )
        assertEquals(undecided, denied.state)
        assertTrue(denied.effects.isEmpty())
    }

    @Test
    fun adoptObservedTreeTable() {
        val checking = HomeCutoverState.CheckingSharedTree(
            CutoverPurpose.Adopt,
        )
        for (tree in listOf(
            SharedTreeState.Present,
            SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
        )) {
            for (lock in listOf(
                OwnerLockState.Absent,
                OwnerLockState.Mine,
            )) {
                val result = go(
                    checking,
                    HomeCutoverEvent.SharedTreeObserved(tree, lock),
                )
                assertEquals(
                    "tree=$tree lock=$lock",
                    HomeCutoverState.ActivePower,
                    result.state,
                )
                assertEquals(
                    listOf(
                        HomeCutoverEffect.AdoptSharedTree,
                        HomeCutoverEffect.ClaimOwnerLock,
                    ),
                    result.effects,
                )
            }
        }
        val blocked = go(
            checking,
            HomeCutoverEvent.SharedTreeObserved(
                SharedTreeState.Present,
                OwnerLockState.OtherLive,
            ),
        )
        assertEquals(
            HomeCutoverState.BlockedByLiveOwner(
                CutoverPurpose.Adopt,
            ),
            blocked.state,
        )
        assertEquals(
            listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            blocked.effects,
        )
        for (lock in listOf(
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
        )) {
            val offered = go(
                checking,
                HomeCutoverEvent.SharedTreeObserved(
                    SharedTreeState.Present,
                    lock,
                ),
            )
            assertEquals(
                HomeCutoverState.TakeoverOffered(
                    CutoverPurpose.Adopt,
                ),
                offered.state,
            )
            assertTrue(offered.effects.isEmpty())
        }
        val corrupt = go(
            checking,
            HomeCutoverEvent.SharedTreeObserved(
                SharedTreeState.Present,
                OwnerLockState.Corrupt,
            ),
        )
        assertEquals(
            HomeCutoverState.CorruptLockOffered(
                CutoverPurpose.Adopt,
            ),
            corrupt.state,
        )
        for (tree in listOf(
            SharedTreeState.Absent,
            SharedTreeState.Empty,
            SharedTreeState.NotChecked,
        )) {
            val missing = go(
                checking,
                HomeCutoverEvent.SharedTreeObserved(
                    tree,
                    OwnerLockState.Absent,
                ),
            )
            assertEquals("tree=$tree", undecided, missing.state)
            assertEquals(
                listOf(
                    HomeCutoverEffect.ShowSharedTreeMissingNotice,
                ),
                missing.effects,
            )
        }
    }

    @Test
    fun takeoverNeedsItsOwnConfirmation() {
        for (offered in listOf<HomeCutoverState>(
            HomeCutoverState.TakeoverOffered(CutoverPurpose.Adopt),
            HomeCutoverState.CorruptLockOffered(
                CutoverPurpose.Adopt,
            ),
        )) {
            // Re-choosing adopt does not confirm a takeover.
            val notYet = go(offered, HomeCutoverEvent.ChooseAdopt)
            assertEquals(offered, notYet.state)
            assertTrue(notYet.effects.isEmpty())

            val confirmed = go(
                offered,
                HomeCutoverEvent.TakeoverConfirmed,
            )
            assertEquals(HomeCutoverState.ActivePower, confirmed.state)
            assertTrue(
                HomeCutoverEffect.AdoptSharedTree in
                    confirmed.effects,
            )
            val declined = go(
                offered,
                HomeCutoverEvent.TakeoverDeclined,
            )
            assertEquals(undecided, declined.state)
            assertTrue(declined.effects.isEmpty())
        }
    }

    @Test
    fun blockedOwnerCanRecheckOrLeave() {
        val blocked = HomeCutoverState.BlockedByLiveOwner(
            CutoverPurpose.Adopt,
        )
        val recheck = go(blocked, HomeCutoverEvent.ChooseAdopt)
        assertEquals(
            HomeCutoverState.CheckingSharedTree(
                CutoverPurpose.Adopt,
            ),
            recheck.state,
        )
        assertEquals(
            listOf(HomeCutoverEffect.CheckSharedTree),
            recheck.effects,
        )
        assertEquals(
            undecided,
            go(blocked, HomeCutoverEvent.BackToChoice).state,
        )
        // No event confirms a takeover out of the blocked state.
        val forced = go(blocked, HomeCutoverEvent.TakeoverConfirmed)
        assertEquals(blocked, forced.state)
        assertTrue(forced.effects.isEmpty())
    }

    // -- Initial state from resolver verdicts ------------------------

    @Test
    fun initialStateTable() {
        fun resolution(
            kind: StorageResolutionKind,
            mode: StorageMode? = null,
            seed: Boolean = false,
        ) = StorageResolution(kind, mode, maySeedStarter = seed)

        assertEquals(
            HomeCutoverState.ActivePrivate,
            HomeCutoverMachine.initialState(
                resolution(
                    StorageResolutionKind.UsePrivate,
                    StorageMode.Private,
                ),
            ).state,
        )
        val seeded = HomeCutoverMachine.initialState(
            resolution(
                StorageResolutionKind.SeedPrivateFresh,
                StorageMode.Private,
                seed = true,
            ),
        )
        assertEquals(
            listOf(HomeCutoverEffect.SeedStarterPrivate),
            seeded.effects,
        )
        val power = HomeCutoverMachine.initialState(
            resolution(
                StorageResolutionKind.UsePower,
                StorageMode.Power,
            ),
        )
        assertEquals(HomeCutoverState.ActivePower, power.state)
        assertEquals(
            listOf(HomeCutoverEffect.ClaimOwnerLock),
            power.effects,
        )
        assertEquals(
            undecided,
            HomeCutoverMachine.initialState(
                resolution(
                    StorageResolutionKind.CutoverChoiceRequired,
                ),
            ).state,
        )
        assertEquals(
            HomeCutoverState.AwaitingGrant(
                CutoverPurpose.RecordedPower,
            ),
            HomeCutoverMachine.initialState(
                resolution(
                    StorageResolutionKind
                        .GrantRequiredForRecordedPower,
                ),
            ).state,
        )
        assertEquals(
            HomeCutoverState.CheckingSharedTree(
                CutoverPurpose.RecordedPower,
            ),
            HomeCutoverMachine.initialState(
                resolution(
                    StorageResolutionKind.CheckSharedTreeRequired,
                ),
            ).state,
        )
    }

    // -- Active modes: per-write lock check --------------------------

    @Test
    fun privateWritesAlwaysAllowed() {
        for (lock in OwnerLockState.entries) {
            val result = go(
                HomeCutoverState.ActivePrivate,
                HomeCutoverEvent.WriteAttempted(lock),
            )
            assertEquals(HomeCutoverState.ActivePrivate, result.state)
            assertEquals(
                listOf(HomeCutoverEffect.AllowWrite),
                result.effects,
            )
        }
    }

    @Test
    fun powerWriteLockTable() {
        for (lock in listOf(
            OwnerLockState.Mine,
            OwnerLockState.Absent,
        )) {
            val result = go(
                HomeCutoverState.ActivePower,
                HomeCutoverEvent.WriteAttempted(lock),
            )
            assertEquals(HomeCutoverState.ActivePower, result.state)
            assertTrue(HomeCutoverEffect.AllowWrite in result.effects)
            assertTrue(
                HomeCutoverEffect.ClaimOwnerLock in result.effects,
            )
        }
        for (lock in listOf(
            OwnerLockState.OtherLive,
            OwnerLockState.Corrupt,
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
        )) {
            val result = go(
                HomeCutoverState.ActivePower,
                HomeCutoverEvent.WriteAttempted(lock),
            )
            assertEquals(
                "lock=$lock",
                HomeCutoverState.ReadOnlyForeignOwner,
                result.state,
            )
            assertTrue(
                HomeCutoverEffect.RefuseWrite in result.effects,
            )
            assertFalse(
                HomeCutoverEffect.AllowWrite in result.effects,
            )
        }
    }

    @Test
    fun lockRefreshLossAndRecovery() {
        val lost = go(
            HomeCutoverState.ActivePower,
            HomeCutoverEvent.LockRefreshDue(
                OwnerLockState.OtherLive,
            ),
        )
        assertEquals(
            HomeCutoverState.ReadOnlyForeignOwner,
            lost.state,
        )
        val refused = go(
            lost.state,
            HomeCutoverEvent.WriteAttempted(OwnerLockState.Mine),
        )
        assertEquals(
            listOf(HomeCutoverEffect.RefuseWrite),
            refused.effects,
        )
        val recovered = go(
            lost.state,
            HomeCutoverEvent.LockRefreshDue(OwnerLockState.Absent),
        )
        assertEquals(HomeCutoverState.ActivePower, recovered.state)
        val stale = go(
            lost.state,
            HomeCutoverEvent.LockRefreshDue(
                OwnerLockState.OtherStale,
            ),
        )
        assertEquals(
            HomeCutoverState.TakeoverOffered(
                CutoverPurpose.RecordedPower,
            ),
            stale.state,
        )
        val stillOut = go(
            lost.state,
            HomeCutoverEvent.LockRefreshDue(
                OwnerLockState.OtherLive,
            ),
        )
        assertEquals(
            HomeCutoverState.ReadOnlyForeignOwner,
            stillOut.state,
        )
    }

    // -- Private -> Power switch -------------------------------------

    @Test
    fun switchToEmptySharedCopies() {
        for (tree in listOf(
            SharedTreeState.Absent,
            SharedTreeState.Empty,
        )) {
            val copying = go(
                HomeCutoverState.ActivePrivate,
                HomeCutoverEvent.SwitchToPowerRequested(
                    tree,
                    OwnerLockState.Absent,
                ),
            )
            assertEquals(
                HomeCutoverState.CopyingToShared,
                copying.state,
            )
            assertEquals(
                listOf(HomeCutoverEffect.CopyPrivateToShared),
                copying.effects,
            )
        }
        val done = go(
            HomeCutoverState.CopyingToShared,
            HomeCutoverEvent.CopySucceeded,
        )
        assertEquals(HomeCutoverState.ActivePower, done.state)
        val failed = go(
            HomeCutoverState.CopyingToShared,
            HomeCutoverEvent.CopyFailed,
        )
        assertEquals(HomeCutoverState.ActivePrivate, failed.state)
        assertTrue(failed.effects.isEmpty())
    }

    @Test
    fun switchToExistingSharedNeedsKeepOrOverwrite() {
        val choice = go(
            HomeCutoverState.ActivePrivate,
            HomeCutoverEvent.SwitchToPowerRequested(
                SharedTreeState.Present,
                OwnerLockState.Absent,
            ),
        )
        assertEquals(
            HomeCutoverState.SwitchChoiceRequired,
            choice.state,
        )
        assertTrue(choice.effects.isEmpty())

        val keep = go(
            choice.state,
            HomeCutoverEvent.SwitchKeepSharedChosen,
        )
        assertEquals(HomeCutoverState.ActivePower, keep.state)

        val overwrite = go(
            choice.state,
            HomeCutoverEvent.SwitchOverwriteChosen,
        )
        assertEquals(HomeCutoverState.CopyingToShared, overwrite.state)
        assertEquals(
            listOf(
                HomeCutoverEffect.PromptBackupBeforeOverwrite,
                HomeCutoverEffect.CopyPrivateToShared,
            ),
            overwrite.effects,
        )

        val cancelled = go(
            choice.state,
            HomeCutoverEvent.SwitchCancelled,
        )
        assertEquals(HomeCutoverState.ActivePrivate, cancelled.state)
        assertTrue(cancelled.effects.isEmpty())
    }

    @Test
    fun switchRespectsLiveOwnerAndGrantFlow() {
        val blocked = go(
            HomeCutoverState.ActivePrivate,
            HomeCutoverEvent.SwitchToPowerRequested(
                SharedTreeState.Present,
                OwnerLockState.OtherLive,
            ),
        )
        assertEquals(
            HomeCutoverState.BlockedByLiveOwner(
                CutoverPurpose.SwitchToPower,
            ),
            blocked.state,
        )
        assertEquals(
            HomeCutoverState.ActivePrivate,
            go(blocked.state, HomeCutoverEvent.BackToChoice).state,
        )

        val awaiting = go(
            HomeCutoverState.ActivePrivate,
            HomeCutoverEvent.SwitchToPowerNeedsGrant,
        )
        assertEquals(
            HomeCutoverState.AwaitingGrant(
                CutoverPurpose.SwitchToPower,
            ),
            awaiting.state,
        )
        assertEquals(
            HomeCutoverState.ActivePrivate,
            go(awaiting.state, HomeCutoverEvent.GrantDenied).state,
        )
        val checking = go(
            awaiting.state,
            HomeCutoverEvent.GrantGranted,
        )
        // After the grant, an existing tree still needs the
        // keep/overwrite choice, not silent adoption.
        val observed = go(
            checking.state,
            HomeCutoverEvent.SharedTreeObserved(
                SharedTreeState.Present,
                OwnerLockState.Absent,
            ),
        )
        assertEquals(
            HomeCutoverState.SwitchChoiceRequired,
            observed.state,
        )
        val observedAbsent = go(
            checking.state,
            HomeCutoverEvent.SharedTreeObserved(
                SharedTreeState.Absent,
                OwnerLockState.Absent,
            ),
        )
        assertEquals(
            HomeCutoverState.CopyingToShared,
            observedAbsent.state,
        )
    }

    // -- Exhaustive sweep --------------------------------------------

    @Test
    fun exhaustiveStateEventInvariants() {
        val states: List<HomeCutoverState> = listOf(
            HomeCutoverState.Undecided,
            HomeCutoverState.RestorePicker,
            HomeCutoverState.SwitchChoiceRequired,
            HomeCutoverState.CopyingToShared,
            HomeCutoverState.ActivePrivate,
            HomeCutoverState.ActivePower,
            HomeCutoverState.ReadOnlyForeignOwner,
        ) + CutoverPurpose.entries.flatMap { purpose ->
            listOf<HomeCutoverState>(
                HomeCutoverState.AwaitingGrant(purpose),
                HomeCutoverState.CheckingSharedTree(purpose),
                HomeCutoverState.BlockedByLiveOwner(purpose),
                HomeCutoverState.TakeoverOffered(purpose),
                HomeCutoverState.CorruptLockOffered(purpose),
            )
        }
        val events: List<HomeCutoverEvent> = listOf(
            HomeCutoverEvent.ChooseStartFresh,
            HomeCutoverEvent.ChooseRestore,
            HomeCutoverEvent.ChooseAdopt,
            HomeCutoverEvent.GrantGranted,
            HomeCutoverEvent.GrantDenied,
            HomeCutoverEvent.TakeoverConfirmed,
            HomeCutoverEvent.TakeoverDeclined,
            HomeCutoverEvent.RestoreSucceeded,
            HomeCutoverEvent.RestoreFailed,
            HomeCutoverEvent.RestoreCancelled,
            HomeCutoverEvent.SwitchToPowerNeedsGrant,
            HomeCutoverEvent.SwitchKeepSharedChosen,
            HomeCutoverEvent.SwitchOverwriteChosen,
            HomeCutoverEvent.SwitchCancelled,
            HomeCutoverEvent.CopySucceeded,
            HomeCutoverEvent.CopyFailed,
            HomeCutoverEvent.BackToChoice,
        ) + SharedTreeState.entries.flatMap { tree ->
            OwnerLockState.entries.map { lock ->
                HomeCutoverEvent.SharedTreeObserved(tree, lock)
            }
        } + OwnerLockState.entries.flatMap { lock ->
            listOf<HomeCutoverEvent>(
                HomeCutoverEvent.WriteAttempted(lock),
                HomeCutoverEvent.LockRefreshDue(lock),
            )
        } + SharedTreeState.entries.flatMap { tree ->
            OwnerLockState.entries.map { lock ->
                HomeCutoverEvent.SwitchToPowerRequested(tree, lock)
            }
        }

        for (state in states) {
            for (event in events) {
                val result = go(state, event)
                val where = "state=$state event=$event"
                // Seeding only from the explicit start-fresh arm.
                if (
                    HomeCutoverEffect.SeedStarterPrivate in
                    result.effects
                ) {
                    assertEquals(where, undecided, state)
                    assertEquals(
                        where,
                        HomeCutoverEvent.ChooseStartFresh,
                        event,
                    )
                }
                // Checking the shared tree only with grant in
                // hand: just granted, re-checking a blocked
                // state, or a switch request that arrived
                // unchecked from ActivePrivate.
                if (
                    HomeCutoverEffect.CheckSharedTree in result.effects
                ) {
                    assertTrue(
                        where,
                        event == HomeCutoverEvent.GrantGranted ||
                            state is
                            HomeCutoverState.BlockedByLiveOwner ||
                            state ==
                            HomeCutoverState.ActivePrivate,
                    )
                }
                // Adoption only via observed-free tree, explicit
                // takeover, keep-shared, or a finished copy.
                if (
                    HomeCutoverEffect.AdoptSharedTree in result.effects
                ) {
                    assertEquals(
                        where,
                        HomeCutoverState.ActivePower,
                        result.state,
                    )
                    assertTrue(
                        where,
                        event is
                            HomeCutoverEvent.SharedTreeObserved ||
                            event ==
                            HomeCutoverEvent.TakeoverConfirmed ||
                            event ==
                            HomeCutoverEvent.SwitchKeepSharedChosen ||
                            event == HomeCutoverEvent.CopySucceeded,
                    )
                }
                // A write is allowed only in an active mode.
                if (HomeCutoverEffect.AllowWrite in result.effects) {
                    assertTrue(
                        where,
                        result.state ==
                            HomeCutoverState.ActivePrivate ||
                            result.state ==
                            HomeCutoverState.ActivePower,
                    )
                }
                // Copying only toward Power, never as a failure
                // fallback.
                if (
                    HomeCutoverEffect.CopyPrivateToShared in
                    result.effects
                ) {
                    assertEquals(
                        where,
                        HomeCutoverState.CopyingToShared,
                        result.state,
                    )
                }
            }
        }
    }
}
