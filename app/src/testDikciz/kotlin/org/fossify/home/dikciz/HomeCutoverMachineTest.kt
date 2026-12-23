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

    private val undecided = HomeCutoverState.Undecided()

    /** Answer the claim-time recheck gate. */
    private fun rechecked(
        state: HomeCutoverState,
        tree: SharedTreeState = SharedTreeState.Present,
        lock: OwnerLockState = OwnerLockState.Absent,
    ) = go(state, HomeCutoverEvent.OwnerLockRechecked(tree, lock))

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
        assertEquals(HomeCutoverState.RestorePicker(), picker.state)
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
                // Free lock still gates on the claim-time
                // recheck; no adopt/claim yet.
                assertEquals(
                    "tree=$tree lock=$lock",
                    HomeCutoverState.AwaitingClaimRecheck(
                        CutoverPurpose.Adopt,
                        PendingPowerAction.AdoptExisting,
                    ),
                    result.state,
                )
                assertEquals(
                    listOf(
                        HomeCutoverEffect
                            .RecheckOwnerLockBeforeClaim,
                    ),
                    result.effects,
                )
                val claimed = rechecked(result.state, tree, lock)
                assertEquals(
                    HomeCutoverState.ActivePower(
                        CutoverPurpose.Adopt,
                    ),
                    claimed.state,
                )
                assertEquals(
                    listOf(
                        HomeCutoverEffect.AdoptSharedTree,
                        HomeCutoverEffect.ClaimOwnerLock,
                    ),
                    claimed.effects,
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
            // Confirmation re-enters the claim gate; the lock
            // may have gone live while the offer was shown.
            assertEquals(
                HomeCutoverState.AwaitingClaimRecheck(
                    CutoverPurpose.Adopt,
                    PendingPowerAction.AdoptExisting,
                ),
                confirmed.state,
            )
            assertFalse(
                HomeCutoverEffect.AdoptSharedTree in
                    confirmed.effects,
            )
            val claimed = rechecked(confirmed.state)
            assertEquals(
                HomeCutoverState.ActivePower(CutoverPurpose.Adopt),
                claimed.state,
            )
            assertTrue(
                HomeCutoverEffect.AdoptSharedTree in
                    claimed.effects,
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
            HomeCutoverState.AwaitingClaimRecheck(
                CutoverPurpose.Adopt,
                PendingPowerAction.AdoptExisting,
            ),
            recheck.state,
        )
        assertEquals(
            listOf(
                HomeCutoverEffect.RecheckOwnerLockBeforeClaim,
            ),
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
        assertEquals(
            HomeCutoverState.AwaitingClaimRecheck(
                CutoverPurpose.RecordedPower,
                PendingPowerAction.ResumeRecordedPower,
            ),
            power.state,
        )
        assertEquals(
            listOf(
                HomeCutoverEffect.RecheckOwnerLockBeforeClaim,
            ),
            power.effects,
        )
        val resumed = rechecked(power.state)
        assertEquals(
            HomeCutoverState.ActivePower(
                CutoverPurpose.RecordedPower,
            ),
            resumed.state,
        )
        assertEquals(
            listOf(HomeCutoverEffect.ClaimOwnerLock),
            resumed.effects,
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
                HomeCutoverState.ActivePower(),
                HomeCutoverEvent.WriteAttempted(lock),
            )
            assertEquals(
                HomeCutoverState.ActivePower(),
                result.state,
            )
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
                HomeCutoverState.ActivePower(),
                HomeCutoverEvent.WriteAttempted(lock),
            )
            assertEquals(
                "lock=$lock",
                HomeCutoverState.ReadOnlyForeignOwner(),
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
            HomeCutoverState.ActivePower(),
            HomeCutoverEvent.LockRefreshDue(
                OwnerLockState.OtherLive,
            ),
        )
        assertEquals(
            HomeCutoverState.ReadOnlyForeignOwner(),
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
        assertEquals(
            HomeCutoverState.AwaitingClaimRecheck(
                CutoverPurpose.RecordedPower,
                PendingPowerAction.ResumeRecordedPower,
            ),
            recovered.state,
        )
        assertEquals(
            HomeCutoverState.ActivePower(),
            rechecked(recovered.state).state,
        )
        val stale = go(
            lost.state,
            HomeCutoverEvent.LockRefreshDue(
                OwnerLockState.OtherStale,
            ),
        )
        assertEquals(
            HomeCutoverState.TakeoverOffered(
                CutoverPurpose.RecordedPower,
                PendingPowerAction.ResumeRecordedPower,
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
            HomeCutoverState.ReadOnlyForeignOwner(),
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
            // Copy is a Power write: claim-time recheck first.
            assertEquals(
                HomeCutoverState.AwaitingClaimRecheck(
                    CutoverPurpose.SwitchToPower,
                    PendingPowerAction.CopyIntoEmpty,
                ),
                copying.state,
            )
            assertEquals(
                listOf(
                    HomeCutoverEffect
                        .RecheckOwnerLockBeforeClaim,
                ),
                copying.effects,
            )
            val released = rechecked(copying.state, tree)
            assertEquals(
                HomeCutoverState.CopyingToShared(
                    PendingPowerAction.CopyIntoEmpty,
                ),
                released.state,
            )
            assertEquals(
                listOf(HomeCutoverEffect.CopyPrivateToShared),
                released.effects,
            )
        }
        val done = go(
            HomeCutoverState.CopyingToShared(),
            HomeCutoverEvent.CopySucceeded,
        )
        assertEquals(
            HomeCutoverState.AwaitingClaimRecheck(
                CutoverPurpose.SwitchToPower,
                PendingPowerAction.KeepExisting,
            ),
            done.state,
        )
        assertEquals(
            HomeCutoverState.ActivePower(
                CutoverPurpose.SwitchToPower,
            ),
            rechecked(done.state).state,
        )
        val failed = go(
            HomeCutoverState.CopyingToShared(),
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
        assertEquals(
            HomeCutoverState.AwaitingClaimRecheck(
                CutoverPurpose.SwitchToPower,
                PendingPowerAction.KeepExisting,
            ),
            keep.state,
        )
        assertEquals(
            HomeCutoverState.ActivePower(
                CutoverPurpose.SwitchToPower,
            ),
            rechecked(keep.state).state,
        )

        val overwrite = go(
            choice.state,
            HomeCutoverEvent.SwitchOverwriteChosen,
        )
        // The prompt gates the copy: prompt effect only.
        assertEquals(
            HomeCutoverState.AwaitingBackupPrompt,
            overwrite.state,
        )
        assertEquals(
            listOf(
                HomeCutoverEffect.PromptBackupBeforeOverwrite,
            ),
            overwrite.effects,
        )
        val confirmed = go(
            overwrite.state,
            HomeCutoverEvent.BackupOverwriteConfirmed(
                backupTaken = true,
            ),
        )
        assertEquals(
            HomeCutoverState.AwaitingClaimRecheck(
                CutoverPurpose.SwitchToPower,
                PendingPowerAction.CopyOverExisting,
            ),
            confirmed.state,
        )
        val copying = rechecked(confirmed.state)
        assertEquals(
            HomeCutoverState.CopyingToShared(
                PendingPowerAction.CopyOverExisting,
            ),
            copying.state,
        )
        assertEquals(
            listOf(HomeCutoverEffect.CopyPrivateToShared),
            copying.effects,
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
                PendingPowerAction.KeepExisting,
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
            HomeCutoverState.AwaitingClaimRecheck(
                CutoverPurpose.SwitchToPower,
                PendingPowerAction.CopyIntoEmpty,
            ),
            observedAbsent.state,
        )
    }

    // -- Exhaustive sweep --------------------------------------------

    @Test
    fun exhaustiveStateEventInvariants() {
        val states: List<HomeCutoverState> = listOf(
            HomeCutoverState.Undecided(),
            HomeCutoverState.Undecided(
                ChoiceOrigin.SharedTreeVanished,
            ),
            HomeCutoverState.RestorePicker(),
            HomeCutoverState.SwitchChoiceRequired,
            HomeCutoverState.AwaitingBackupPrompt,
            HomeCutoverState.ActivePrivate,
        ) + CutoverPurpose.entries.flatMap { purpose ->
            listOf<HomeCutoverState>(
                HomeCutoverState.AwaitingGrant(purpose),
                HomeCutoverState.CheckingSharedTree(purpose),
                HomeCutoverState.ActivePower(purpose),
                HomeCutoverState.ReadOnlyForeignOwner(purpose),
            ) + PendingPowerAction.entries.flatMap { pending ->
                listOf<HomeCutoverState>(
                    HomeCutoverState.BlockedByLiveOwner(
                        purpose, pending,
                    ),
                    HomeCutoverState.TakeoverOffered(
                        purpose, pending,
                    ),
                    HomeCutoverState.CorruptLockOffered(
                        purpose, pending,
                    ),
                    HomeCutoverState.AwaitingClaimRecheck(
                        purpose, pending,
                    ),
                    HomeCutoverState.CopyingToShared(pending),
                )
            }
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
            HomeCutoverEvent.BackupOverwriteConfirmed(true),
            HomeCutoverEvent.BackupOverwriteConfirmed(false),
            HomeCutoverEvent.BackupOverwriteCancelled,
        ) + SharedTreeState.entries.flatMap { tree ->
            OwnerLockState.entries.map { lock ->
                HomeCutoverEvent.OwnerLockRechecked(tree, lock)
            }
        } + SharedTreeState.entries.flatMap { tree ->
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
                    assertTrue(
                        where,
                        state is HomeCutoverState.Undecided,
                    )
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
                            state ==
                            HomeCutoverState.ActivePrivate,
                    )
                }
                // Claim/adopt/copy writes only out of the
                // claim-time recheck gate answering a free
                // lock (ActivePower per-write/refresh claim is
                // the one exception: its event carries the
                // fresh lock itself).
                val gatedWrite =
                    HomeCutoverEffect.AdoptSharedTree in
                        result.effects ||
                        HomeCutoverEffect.CopyPrivateToShared in
                        result.effects ||
                        (HomeCutoverEffect.ClaimOwnerLock in
                            result.effects &&
                            state !is
                            HomeCutoverState.ActivePower)
                if (gatedWrite) {
                    assertTrue(
                        where,
                        state is
                            HomeCutoverState.AwaitingClaimRecheck,
                    )
                    assertTrue(
                        where,
                        event is
                            HomeCutoverEvent.OwnerLockRechecked &&
                            event.ownerLock in setOf(
                                OwnerLockState.Mine,
                                OwnerLockState.Absent,
                            ),
                    )
                }
                // The backup prompt never rides with the copy.
                if (
                    HomeCutoverEffect.PromptBackupBeforeOverwrite in
                    result.effects
                ) {
                    assertEquals(
                        where,
                        HomeCutoverEvent.SwitchOverwriteChosen,
                        event,
                    )
                    assertFalse(
                        where,
                        HomeCutoverEffect.CopyPrivateToShared in
                            result.effects,
                    )
                }
                // A write is allowed only in an active mode.
                if (HomeCutoverEffect.AllowWrite in result.effects) {
                    assertTrue(
                        where,
                        result.state ==
                            HomeCutoverState.ActivePrivate ||
                            result.state is
                            HomeCutoverState.ActivePower,
                    )
                }
                if (
                    HomeCutoverEffect.CopyPrivateToShared in
                    result.effects
                ) {
                    assertTrue(
                        where,
                        result.state is
                            HomeCutoverState.CopyingToShared,
                    )
                }
            }
        }
    }

    // -- Claim-time recheck, backup gate, origin context --------

    @Test
    fun claimRecheckCatchesLockTurningLive() {
        val gate = HomeCutoverState.AwaitingClaimRecheck(
            CutoverPurpose.Adopt,
            PendingPowerAction.AdoptExisting,
        )
        val blocked = rechecked(
            gate,
            lock = OwnerLockState.OtherLive,
        )
        assertEquals(
            HomeCutoverState.BlockedByLiveOwner(
                CutoverPurpose.Adopt,
                PendingPowerAction.AdoptExisting,
            ),
            blocked.state,
        )
        assertTrue(blocked.effects.none {
            it == HomeCutoverEffect.ClaimOwnerLock ||
                it == HomeCutoverEffect.AdoptSharedTree
        })
        for (lock in listOf(
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
        )) {
            assertEquals(
                HomeCutoverState.TakeoverOffered(
                    CutoverPurpose.Adopt,
                    PendingPowerAction.AdoptExisting,
                ),
                rechecked(gate, lock = lock).state,
            )
        }
        assertEquals(
            HomeCutoverState.CorruptLockOffered(
                CutoverPurpose.Adopt,
                PendingPowerAction.AdoptExisting,
            ),
            rechecked(gate, lock = OwnerLockState.Corrupt).state,
        )
        val vanished = rechecked(
            gate,
            tree = SharedTreeState.Absent,
        )
        assertEquals(undecided, vanished.state)
        assertEquals(
            listOf(
                HomeCutoverEffect.ShowSharedTreeMissingNotice,
            ),
            vanished.effects,
        )
        // No other event releases the gate.
        for (event in listOf(
            HomeCutoverEvent.TakeoverConfirmed,
            HomeCutoverEvent.CopySucceeded,
            HomeCutoverEvent.SwitchKeepSharedChosen,
        )) {
            val held = go(gate, event)
            assertEquals(gate, held.state)
            assertTrue(held.effects.isEmpty())
        }
    }

    @Test
    fun switchEmptyStaleOrCorruptLockNeedsConfirmation() {
        for ((lock, offered) in listOf(
            OwnerLockState.OtherStale to
                HomeCutoverState.TakeoverOffered(
                    CutoverPurpose.SwitchToPower,
                    PendingPowerAction.CopyIntoEmpty,
                ),
            OwnerLockState.OtherUninstalled to
                HomeCutoverState.TakeoverOffered(
                    CutoverPurpose.SwitchToPower,
                    PendingPowerAction.CopyIntoEmpty,
                ),
            OwnerLockState.Corrupt to
                HomeCutoverState.CorruptLockOffered(
                    CutoverPurpose.SwitchToPower,
                    PendingPowerAction.CopyIntoEmpty,
                ),
        )) {
            for (tree in listOf(
                SharedTreeState.Empty,
                SharedTreeState.Absent,
            )) {
                val result = go(
                    HomeCutoverState.ActivePrivate,
                    HomeCutoverEvent.SwitchToPowerRequested(
                        tree, lock,
                    ),
                )
                assertEquals("tree=$tree lock=$lock", offered,
                    result.state)
                assertTrue(result.effects.isEmpty())
                // Declining returns to Private, untouched.
                assertEquals(
                    HomeCutoverState.ActivePrivate,
                    go(
                        result.state,
                        HomeCutoverEvent.TakeoverDeclined,
                    ).state,
                )
                // Confirming copies into the empty tree; it
                // does not adopt emptiness.
                val gate = go(
                    result.state,
                    HomeCutoverEvent.TakeoverConfirmed,
                )
                val copying = rechecked(gate.state, tree)
                assertEquals(
                    HomeCutoverState.CopyingToShared(
                        PendingPowerAction.CopyIntoEmpty,
                    ),
                    copying.state,
                )
                assertEquals(
                    listOf(
                        HomeCutoverEffect.CopyPrivateToShared,
                    ),
                    copying.effects,
                )
            }
        }
    }

    @Test
    fun backupPromptGatesOverwriteCopy() {
        val prompt = HomeCutoverState.AwaitingBackupPrompt
        for (event in listOf(
            HomeCutoverEvent.SwitchOverwriteChosen,
            HomeCutoverEvent.CopySucceeded,
            HomeCutoverEvent.TakeoverConfirmed,
        )) {
            val held = go(prompt, event)
            assertEquals(prompt, held.state)
            assertTrue(held.effects.isEmpty())
        }
        assertEquals(
            HomeCutoverState.SwitchChoiceRequired,
            go(
                prompt,
                HomeCutoverEvent.BackupOverwriteCancelled,
            ).state,
        )
        // Declining the backup but confirming the overwrite
        // still passes through the claim gate before copying.
        val gate = go(
            prompt,
            HomeCutoverEvent.BackupOverwriteConfirmed(
                backupTaken = false,
            ),
        )
        assertFalse(
            HomeCutoverEffect.CopyPrivateToShared in gate.effects,
        )
        val blocked = rechecked(
            gate.state,
            lock = OwnerLockState.OtherLive,
        )
        assertEquals(
            HomeCutoverState.BlockedByLiveOwner(
                CutoverPurpose.SwitchToPower,
                PendingPowerAction.CopyOverExisting,
            ),
            blocked.state,
        )
        // Blocked re-check resumes the overwrite copy.
        val resumed = go(
            blocked.state,
            HomeCutoverEvent.ChooseAdopt,
        )
        assertEquals(
            HomeCutoverState.CopyingToShared(
                PendingPowerAction.CopyOverExisting,
            ),
            rechecked(resumed.state).state,
        )
    }

    @Test
    fun originContextSurvivesDeclinesAndRestore() {
        // Recorded-power takeover decline lands on the
        // recorded-power choice, not first-run.
        val recorded = HomeCutoverState.TakeoverOffered(
            CutoverPurpose.RecordedPower,
            PendingPowerAction.ResumeRecordedPower,
        )
        assertEquals(
            HomeCutoverState.Undecided(
                ChoiceOrigin.RecordedPower,
            ),
            go(recorded, HomeCutoverEvent.TakeoverDeclined).state,
        )
        // Vanished-tree origin survives the restore arm.
        val vanished = HomeCutoverState.Undecided(
            ChoiceOrigin.SharedTreeVanished,
        )
        val picker = go(vanished, HomeCutoverEvent.ChooseRestore)
        assertEquals(
            HomeCutoverState.RestorePicker(
                ChoiceOrigin.SharedTreeVanished,
            ),
            picker.state,
        )
        assertEquals(
            vanished,
            go(picker.state, HomeCutoverEvent.RestoreFailed).state,
        )
        // Read-only keeps the entry origin for its takeover.
        val readOnly = HomeCutoverState.ReadOnlyForeignOwner(
            CutoverPurpose.SwitchToPower,
        )
        assertEquals(
            HomeCutoverState.TakeoverOffered(
                CutoverPurpose.SwitchToPower,
                PendingPowerAction.ResumeRecordedPower,
            ),
            go(
                readOnly,
                HomeCutoverEvent.LockRefreshDue(
                    OwnerLockState.OtherStale,
                ),
            ).state,
        )
    }
}
