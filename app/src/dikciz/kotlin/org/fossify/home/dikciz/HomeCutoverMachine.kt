package org.fossify.home.dikciz

/**
 * Pure cutover state machine for P3b (NEXT-QUEUE-V3 §8.1,
 * MILESTONE-PLAN §4.6). [StorageRootResolver] decides the
 * steady state from facts; this machine owns the transitions
 * that need a person: the three-way first-run choice (start
 * fresh / restore from backup / adopt the existing shared
 * tree), the all-files grant that adoption requires before the
 * shared tree may even be checked, ownership takeover, the
 * later Private -> Power switch, and losing the owner lock
 * mid-session.
 *
 * Invariants the table tests pin:
 *
 * - Nothing is seeded before the user chooses: the only
 *   [HomeCutoverEffect.SeedStarterPrivate] emissions follow an
 *   explicit start-fresh choice (or a resolver verdict that
 *   already proved seeding is safe).
 * - The shared tree is never checked before the grant:
 *   [HomeCutoverEffect.CheckSharedTree] is emitted only from a
 *   grant-granted event or a state that already holds it.
 * - Adoption never writes while another package's lock is
 *   live, and takeover always needs its own explicit
 *   confirmation event, separate from choosing adopt.
 * - Every Power-mode write re-checks the lock; losing it moves
 *   to read-only with a notice instead of writing anyway.
 * - Cancelling or failing any arm returns to the choice (or
 *   the previous active mode) with data untouched; no failure
 *   path seeds, copies over, or deletes a tree.
 *
 * The machine is pure: callers execute effects and feed results
 * back as events. Process death is handled by re-resolving
 * facts and calling [HomeCutoverMachine.initialState] again;
 * no state here needs persisting beyond the recorded mode.
 */
internal enum class CutoverPurpose {
    /** First-run adopt arm of the three-way choice. */
    Adopt,

    /** Recorded Power mode re-acquiring its grant. */
    RecordedPower,

    /** Settings switch from Private to Power. */
    SwitchToPower,
}

internal sealed interface HomeCutoverState {
    /** Three-way choice on screen; nothing seeded yet. */
    data object Undecided : HomeCutoverState

    /** Waiting for the all-files-access grant decision. */
    data class AwaitingGrant(
        val purpose: CutoverPurpose,
    ) : HomeCutoverState

    /** Grant held; caller is checking the shared tree. */
    data class CheckingSharedTree(
        val purpose: CutoverPurpose,
    ) : HomeCutoverState

    /** SAF backup picker / restore in progress. */
    data object RestorePicker : HomeCutoverState

    /** Another installed package holds a live owner lock. */
    data class BlockedByLiveOwner(
        val purpose: CutoverPurpose,
    ) : HomeCutoverState

    /** Stale/uninstalled owner; takeover needs confirmation. */
    data class TakeoverOffered(
        val purpose: CutoverPurpose,
    ) : HomeCutoverState

    /** Unreadable lock; takeover needs confirmation. */
    data class CorruptLockOffered(
        val purpose: CutoverPurpose,
    ) : HomeCutoverState

    /**
     * Private -> Power switch where a shared tree with config
     * already exists: keep it or overwrite it (backup first).
     */
    data object SwitchChoiceRequired : HomeCutoverState

    /** Copying the private tree into an empty shared tree. */
    data object CopyingToShared : HomeCutoverState

    data object ActivePrivate : HomeCutoverState
    data object ActivePower : HomeCutoverState

    /** Power tree visible but another package owns writes. */
    data object ReadOnlyForeignOwner : HomeCutoverState
}

internal sealed interface HomeCutoverEvent {
    data object ChooseStartFresh : HomeCutoverEvent
    data object ChooseRestore : HomeCutoverEvent
    data object ChooseAdopt : HomeCutoverEvent
    data object GrantGranted : HomeCutoverEvent
    data object GrantDenied : HomeCutoverEvent

    /** Result of checking the shared tree under the grant. */
    data class SharedTreeObserved(
        val tree: SharedTreeState,
        val ownerLock: OwnerLockState,
    ) : HomeCutoverEvent

    data object TakeoverConfirmed : HomeCutoverEvent
    data object TakeoverDeclined : HomeCutoverEvent
    data object RestoreSucceeded : HomeCutoverEvent
    data object RestoreFailed : HomeCutoverEvent
    data object RestoreCancelled : HomeCutoverEvent

    /** A Power-mode write is about to happen; lock re-checked. */
    data class WriteAttempted(
        val ownerLock: OwnerLockState,
    ) : HomeCutoverEvent

    /** Periodic lock refresh tick with the lock as observed. */
    data class LockRefreshDue(
        val ownerLock: OwnerLockState,
    ) : HomeCutoverEvent

    /** Settings: switch Private -> Power (grant already held). */
    data class SwitchToPowerRequested(
        val tree: SharedTreeState,
        val ownerLock: OwnerLockState,
    ) : HomeCutoverEvent

    /** Settings switch without the grant yet. */
    data object SwitchToPowerNeedsGrant : HomeCutoverEvent
    data object SwitchKeepSharedChosen : HomeCutoverEvent
    data object SwitchOverwriteChosen : HomeCutoverEvent
    data object SwitchCancelled : HomeCutoverEvent
    data object CopySucceeded : HomeCutoverEvent
    data object CopyFailed : HomeCutoverEvent

    /** Leave a blocked/offered state back to the choice. */
    data object BackToChoice : HomeCutoverEvent
}

internal sealed interface HomeCutoverEffect {
    /** Seed the starter into `filesDir/home/` and record Private. */
    data object SeedStarterPrivate : HomeCutoverEffect

    /** Record Private without seeding (restore filled the tree). */
    data object RecordPrivateMode : HomeCutoverEffect

    /** Launch the SAF backup picker. */
    data object LaunchRestorePicker : HomeCutoverEffect

    /** Request all-files access. */
    data object RequestAllFilesGrant : HomeCutoverEffect

    /** Stat the shared tree and its owner lock (grant held). */
    data object CheckSharedTree : HomeCutoverEffect

    /** Adopt the shared tree as the sole root; record Power. */
    data object AdoptSharedTree : HomeCutoverEffect

    /** Write/refresh `.owner-package` as this package. */
    data object ClaimOwnerLock : HomeCutoverEffect

    /** Tell the user another package owns the tree. */
    data object ShowLiveOwnerNotice : HomeCutoverEffect

    /** Tell the user the shared tree was not found. */
    data object ShowSharedTreeMissingNotice : HomeCutoverEffect

    /** Tell the user writes are now read-only, and why. */
    data object ShowReadOnlyNotice : HomeCutoverEffect

    /** Offer a backup before overwriting the shared tree. */
    data object PromptBackupBeforeOverwrite : HomeCutoverEffect

    /** Copy-move the private tree into the shared tree. */
    data object CopyPrivateToShared : HomeCutoverEffect

    /** The pending write may proceed. */
    data object AllowWrite : HomeCutoverEffect

    /** The pending write is refused. */
    data object RefuseWrite : HomeCutoverEffect
}

internal data class HomeCutoverTransition(
    val state: HomeCutoverState,
    val effects: List<HomeCutoverEffect> = emptyList(),
)

internal object HomeCutoverMachine {

    /** Entry state for a resolver verdict (also after restart). */
    fun initialState(
        resolution: StorageResolution,
    ): HomeCutoverTransition = when (resolution.kind) {
        StorageResolutionKind.UsePrivate,
        StorageResolutionKind.SeedPrivateFresh,
        -> HomeCutoverTransition(
            HomeCutoverState.ActivePrivate,
            if (resolution.maySeedStarter) {
                listOf(HomeCutoverEffect.SeedStarterPrivate)
            } else {
                emptyList()
            },
        )
        StorageResolutionKind.UsePower -> HomeCutoverTransition(
            HomeCutoverState.ActivePower,
            listOf(HomeCutoverEffect.ClaimOwnerLock),
        )
        StorageResolutionKind.CutoverChoiceRequired,
        StorageResolutionKind.SharedTreeVanishedChoiceRequired,
        -> HomeCutoverTransition(HomeCutoverState.Undecided)
        StorageResolutionKind.CheckSharedTreeRequired ->
            HomeCutoverTransition(
                HomeCutoverState.CheckingSharedTree(
                    CutoverPurpose.RecordedPower,
                ),
                listOf(HomeCutoverEffect.CheckSharedTree),
            )
        StorageResolutionKind.GrantRequiredForRecordedPower ->
            HomeCutoverTransition(
                HomeCutoverState.AwaitingGrant(
                    CutoverPurpose.RecordedPower,
                ),
                listOf(HomeCutoverEffect.RequestAllFilesGrant),
            )
        StorageResolutionKind.BlockedByLiveOwner ->
            HomeCutoverTransition(
                HomeCutoverState.BlockedByLiveOwner(
                    CutoverPurpose.RecordedPower,
                ),
                listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            )
        StorageResolutionKind.TakeoverAvailable ->
            HomeCutoverTransition(
                HomeCutoverState.TakeoverOffered(
                    CutoverPurpose.RecordedPower,
                ),
            )
        StorageResolutionKind.CorruptLockChoiceRequired ->
            HomeCutoverTransition(
                HomeCutoverState.CorruptLockOffered(
                    CutoverPurpose.RecordedPower,
                ),
            )
    }

    fun transition(
        state: HomeCutoverState,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (state) {
        HomeCutoverState.Undecided -> fromUndecided(event)
        is HomeCutoverState.AwaitingGrant ->
            fromAwaitingGrant(state, event)
        is HomeCutoverState.CheckingSharedTree ->
            fromChecking(state, event)
        HomeCutoverState.RestorePicker -> fromRestorePicker(event)
        is HomeCutoverState.BlockedByLiveOwner ->
            fromBlocked(state, event)
        is HomeCutoverState.TakeoverOffered ->
            fromTakeoverOffered(state, state.purpose, event)
        is HomeCutoverState.CorruptLockOffered ->
            fromTakeoverOffered(state, state.purpose, event)
        HomeCutoverState.SwitchChoiceRequired ->
            fromSwitchChoice(event)
        HomeCutoverState.CopyingToShared -> fromCopying(event)
        HomeCutoverState.ActivePrivate -> fromActivePrivate(event)
        HomeCutoverState.ActivePower -> fromActivePower(event)
        HomeCutoverState.ReadOnlyForeignOwner ->
            fromReadOnly(event)
    }

    private fun stay(
        state: HomeCutoverState,
    ): HomeCutoverTransition = HomeCutoverTransition(state)

    private fun fromUndecided(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.ChooseStartFresh -> HomeCutoverTransition(
            HomeCutoverState.ActivePrivate,
            listOf(HomeCutoverEffect.SeedStarterPrivate),
        )
        HomeCutoverEvent.ChooseRestore -> HomeCutoverTransition(
            HomeCutoverState.RestorePicker,
            listOf(HomeCutoverEffect.LaunchRestorePicker),
        )
        HomeCutoverEvent.ChooseAdopt -> HomeCutoverTransition(
            HomeCutoverState.AwaitingGrant(CutoverPurpose.Adopt),
            listOf(HomeCutoverEffect.RequestAllFilesGrant),
        )
        else -> stay(HomeCutoverState.Undecided)
    }

    private fun fromAwaitingGrant(
        state: HomeCutoverState.AwaitingGrant,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.GrantGranted -> HomeCutoverTransition(
            HomeCutoverState.CheckingSharedTree(state.purpose),
            listOf(HomeCutoverEffect.CheckSharedTree),
        )
        HomeCutoverEvent.GrantDenied, HomeCutoverEvent.BackToChoice ->
            HomeCutoverTransition(backTarget(state.purpose))
        else -> stay(state)
    }

    private fun fromChecking(
        state: HomeCutoverState.CheckingSharedTree,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.SharedTreeObserved ->
            observed(state.purpose, event)
        HomeCutoverEvent.BackToChoice ->
            HomeCutoverTransition(backTarget(state.purpose))
        else -> stay(state)
    }

    private fun observed(
        purpose: CutoverPurpose,
        event: HomeCutoverEvent.SharedTreeObserved,
    ): HomeCutoverTransition {
        if (purpose == CutoverPurpose.SwitchToPower) {
            if (event.tree == SharedTreeState.NotChecked) {
                // Caller has not checked yet; stay put instead
                // of re-emitting the check in a loop.
                return stay(
                    HomeCutoverState.CheckingSharedTree(purpose),
                )
            }
            // A settings switch is not an adoption: an existing
            // shared tree needs the keep/overwrite choice and an
            // absent one needs the copy, per switchRequested.
            return switchRequested(
                HomeCutoverEvent.SwitchToPowerRequested(
                    event.tree,
                    event.ownerLock,
                ),
            )
        }
        val treePresent = event.tree in setOf(
            SharedTreeState.Present,
            SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
        )
        if (!treePresent) {
            // Adopt found nothing (or the recorded tree is
            // gone): back to the choice with a notice. Seeding
            // here would silently start over.
            return HomeCutoverTransition(
                backTarget(purpose),
                listOf(
                    HomeCutoverEffect.ShowSharedTreeMissingNotice,
                ),
            )
        }
        return when (event.ownerLock) {
            OwnerLockState.Mine, OwnerLockState.Absent ->
                HomeCutoverTransition(
                    HomeCutoverState.ActivePower,
                    listOf(
                        HomeCutoverEffect.AdoptSharedTree,
                        HomeCutoverEffect.ClaimOwnerLock,
                    ),
                )
            OwnerLockState.OtherLive -> HomeCutoverTransition(
                HomeCutoverState.BlockedByLiveOwner(purpose),
                listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            )
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
            -> HomeCutoverTransition(
                HomeCutoverState.TakeoverOffered(purpose),
            )
            OwnerLockState.Corrupt -> HomeCutoverTransition(
                HomeCutoverState.CorruptLockOffered(purpose),
            )
        }
    }

    private fun fromRestorePicker(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.RestoreSucceeded -> HomeCutoverTransition(
            HomeCutoverState.ActivePrivate,
            listOf(HomeCutoverEffect.RecordPrivateMode),
        )
        HomeCutoverEvent.RestoreFailed,
        HomeCutoverEvent.RestoreCancelled,
        -> stay(HomeCutoverState.Undecided)
        else -> stay(HomeCutoverState.RestorePicker)
    }

    private fun fromBlocked(
        state: HomeCutoverState.BlockedByLiveOwner,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        // Re-checking is allowed (the other package may have
        // stopped); it goes through the grant-held check again.
        HomeCutoverEvent.ChooseAdopt -> HomeCutoverTransition(
            HomeCutoverState.CheckingSharedTree(state.purpose),
            listOf(HomeCutoverEffect.CheckSharedTree),
        )
        HomeCutoverEvent.BackToChoice ->
            HomeCutoverTransition(backTarget(state.purpose))
        else -> stay(state)
    }

    private fun fromTakeoverOffered(
        state: HomeCutoverState,
        purpose: CutoverPurpose,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.TakeoverConfirmed ->
            HomeCutoverTransition(
                HomeCutoverState.ActivePower,
                listOf(
                    HomeCutoverEffect.AdoptSharedTree,
                    HomeCutoverEffect.ClaimOwnerLock,
                ),
            )
        HomeCutoverEvent.TakeoverDeclined,
        HomeCutoverEvent.BackToChoice,
        -> HomeCutoverTransition(backTarget(purpose))
        else -> stay(state)
    }

    private fun fromSwitchChoice(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.SwitchKeepSharedChosen ->
            HomeCutoverTransition(
                HomeCutoverState.ActivePower,
                listOf(
                    HomeCutoverEffect.AdoptSharedTree,
                    HomeCutoverEffect.ClaimOwnerLock,
                ),
            )
        HomeCutoverEvent.SwitchOverwriteChosen ->
            HomeCutoverTransition(
                HomeCutoverState.CopyingToShared,
                listOf(
                    HomeCutoverEffect.PromptBackupBeforeOverwrite,
                    HomeCutoverEffect.CopyPrivateToShared,
                ),
            )
        HomeCutoverEvent.SwitchCancelled,
        HomeCutoverEvent.BackToChoice,
        -> stay(HomeCutoverState.ActivePrivate)
        else -> stay(HomeCutoverState.SwitchChoiceRequired)
    }

    private fun fromCopying(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.CopySucceeded -> HomeCutoverTransition(
            HomeCutoverState.ActivePower,
            listOf(
                HomeCutoverEffect.AdoptSharedTree,
                HomeCutoverEffect.ClaimOwnerLock,
            ),
        )
        // A failed copy leaves Private active and untouched;
        // the shared side is the caller's staged-copy problem
        // (BK-1/BK-2), never a reason to switch roots.
        HomeCutoverEvent.CopyFailed ->
            stay(HomeCutoverState.ActivePrivate)
        else -> stay(HomeCutoverState.CopyingToShared)
    }

    private fun fromActivePrivate(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.WriteAttempted -> HomeCutoverTransition(
            HomeCutoverState.ActivePrivate,
            listOf(HomeCutoverEffect.AllowWrite),
        )
        HomeCutoverEvent.SwitchToPowerNeedsGrant ->
            HomeCutoverTransition(
                HomeCutoverState.AwaitingGrant(
                    CutoverPurpose.SwitchToPower,
                ),
                listOf(HomeCutoverEffect.RequestAllFilesGrant),
            )
        is HomeCutoverEvent.SwitchToPowerRequested ->
            switchRequested(event)
        else -> stay(HomeCutoverState.ActivePrivate)
    }

    private fun switchRequested(
        event: HomeCutoverEvent.SwitchToPowerRequested,
    ): HomeCutoverTransition {
        if (event.ownerLock == OwnerLockState.OtherLive) {
            return HomeCutoverTransition(
                HomeCutoverState.BlockedByLiveOwner(
                    CutoverPurpose.SwitchToPower,
                ),
                listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            )
        }
        return when (event.tree) {
            SharedTreeState.Absent, SharedTreeState.Empty ->
                HomeCutoverTransition(
                    HomeCutoverState.CopyingToShared,
                    listOf(HomeCutoverEffect.CopyPrivateToShared),
                )
            SharedTreeState.Present, SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
            -> when (event.ownerLock) {
                OwnerLockState.OtherStale,
                OwnerLockState.OtherUninstalled,
                -> HomeCutoverTransition(
                    HomeCutoverState.TakeoverOffered(
                        CutoverPurpose.SwitchToPower,
                    ),
                )
                OwnerLockState.Corrupt -> HomeCutoverTransition(
                    HomeCutoverState.CorruptLockOffered(
                        CutoverPurpose.SwitchToPower,
                    ),
                )
                else -> stay(HomeCutoverState.SwitchChoiceRequired)
            }
            SharedTreeState.NotChecked ->
                // Caller must check under the grant first.
                HomeCutoverTransition(
                    HomeCutoverState.CheckingSharedTree(
                        CutoverPurpose.SwitchToPower,
                    ),
                    listOf(HomeCutoverEffect.CheckSharedTree),
                )
        }
    }

    private fun fromActivePower(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.WriteAttempted ->
            when (ownerWriteGate(event.ownerLock)) {
                OwnerWriteGate.Allow -> HomeCutoverTransition(
                    HomeCutoverState.ActivePower,
                    listOf(
                        HomeCutoverEffect.AllowWrite,
                        HomeCutoverEffect.ClaimOwnerLock,
                    ),
                )
                OwnerWriteGate.AllowAndClaim ->
                    HomeCutoverTransition(
                        HomeCutoverState.ActivePower,
                        listOf(
                            HomeCutoverEffect.ClaimOwnerLock,
                            HomeCutoverEffect.AllowWrite,
                        ),
                    )
                OwnerWriteGate.ReadOnly,
                OwnerWriteGate.TakeoverRequired,
                -> HomeCutoverTransition(
                    HomeCutoverState.ReadOnlyForeignOwner,
                    listOf(
                        HomeCutoverEffect.RefuseWrite,
                        HomeCutoverEffect.ShowReadOnlyNotice,
                    ),
                )
            }
        is HomeCutoverEvent.LockRefreshDue ->
            when (ownerWriteGate(event.ownerLock)) {
                OwnerWriteGate.Allow,
                OwnerWriteGate.AllowAndClaim,
                -> HomeCutoverTransition(
                    HomeCutoverState.ActivePower,
                    listOf(HomeCutoverEffect.ClaimOwnerLock),
                )
                OwnerWriteGate.ReadOnly,
                OwnerWriteGate.TakeoverRequired,
                -> HomeCutoverTransition(
                    HomeCutoverState.ReadOnlyForeignOwner,
                    listOf(HomeCutoverEffect.ShowReadOnlyNotice),
                )
            }
        else -> stay(HomeCutoverState.ActivePower)
    }

    private fun fromReadOnly(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.WriteAttempted -> HomeCutoverTransition(
            HomeCutoverState.ReadOnlyForeignOwner,
            listOf(HomeCutoverEffect.RefuseWrite),
        )
        is HomeCutoverEvent.LockRefreshDue ->
            when (event.ownerLock) {
                // Ownership came back (or the lock vanished):
                // claim it and resume writing.
                OwnerLockState.Mine, OwnerLockState.Absent ->
                    HomeCutoverTransition(
                        HomeCutoverState.ActivePower,
                        listOf(HomeCutoverEffect.ClaimOwnerLock),
                    )
                OwnerLockState.OtherStale,
                OwnerLockState.OtherUninstalled,
                -> HomeCutoverTransition(
                    HomeCutoverState.TakeoverOffered(
                        CutoverPurpose.RecordedPower,
                    ),
                )
                OwnerLockState.OtherLive, OwnerLockState.Corrupt ->
                    stay(HomeCutoverState.ReadOnlyForeignOwner)
            }
        HomeCutoverEvent.BackToChoice ->
            stay(HomeCutoverState.Undecided)
        else -> stay(HomeCutoverState.ReadOnlyForeignOwner)
    }

    /**
     * Where abandoning an arm lands: the first-run choice for
     * adopt/recorded-power, the still-active Private mode for a
     * settings switch.
     */
    private fun backTarget(
        purpose: CutoverPurpose,
    ): HomeCutoverState = when (purpose) {
        CutoverPurpose.Adopt, CutoverPurpose.RecordedPower ->
            HomeCutoverState.Undecided
        CutoverPurpose.SwitchToPower ->
            HomeCutoverState.ActivePrivate
    }
}
