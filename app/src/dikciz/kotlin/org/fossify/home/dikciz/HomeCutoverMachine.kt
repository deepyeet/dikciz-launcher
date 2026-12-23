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
 * - Claim-time recheck: no transition emits
 *   [HomeCutoverEffect.ClaimOwnerLock],
 *   [HomeCutoverEffect.AdoptSharedTree] or
 *   [HomeCutoverEffect.CopyPrivateToShared] on the strength of
 *   an earlier observation. Every such write is gated by
 *   [HomeCutoverState.AwaitingClaimRecheck]: entering it emits
 *   [HomeCutoverEffect.RecheckOwnerLockBeforeClaim], and only
 *   the answering [HomeCutoverEvent.OwnerLockRechecked] --
 *   which the caller must gather immediately before the write
 *   -- can release the write. A lock that turned live in the
 *   meantime blocks; stale/corrupt re-offers takeover. The
 *   per-write check in ActivePower is the same rule carried
 *   in the write event itself.
 * - The backup prompt gates the overwrite copy: choosing
 *   overwrite only prompts; the copy is released by the
 *   prompt's own answer event, never in the same transition.
 * - Origin context is never dropped: blocked / takeover /
 *   corrupt / copying / read-only states carry the purpose
 *   that entered them and the pending action they were about
 *   to perform, so declining, failing or re-checking returns
 *   to the right place and resumes the right action (a
 *   takeover confirmed for a copy into an empty tree copies;
 *   it does not adopt the empty tree).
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

    /** Recorded Power mode re-acquiring its grant/tree. */
    RecordedPower,

    /** Settings switch from Private to Power. */
    SwitchToPower,
}

/** Why the three-way choice is on screen. */
internal enum class ChoiceOrigin {
    /** Fresh / cross-package install: nothing recorded. */
    FirstRun,

    /** Recorded Power, but the shared tree vanished. */
    SharedTreeVanished,

    /** Recorded Power arm abandoned (blocked/declined). */
    RecordedPower,
}

/**
 * What a blocked/offered/rechecking state will do once the
 * lock allows it. Carrying this is what stops a confirmed
 * takeover from performing the wrong action.
 */
internal enum class PendingPowerAction {
    /** Adopt the existing shared tree (first-run/recorded). */
    AdoptExisting,

    /** Resume recorded Power; claim only, no adoption. */
    ResumeRecordedPower,

    /** Switch: keep the existing shared tree. */
    KeepExisting,

    /** Switch: copy the private tree into an empty/absent one. */
    CopyIntoEmpty,

    /** Switch: copy the private tree over an existing one. */
    CopyOverExisting,
}

internal sealed interface HomeCutoverState {
    /** Three-way choice on screen; nothing seeded yet. */
    data class Undecided(
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
    ) : HomeCutoverState

    /** Waiting for the all-files-access grant decision. */
    data class AwaitingGrant(
        val purpose: CutoverPurpose,
    ) : HomeCutoverState

    /** Grant held; caller is checking the shared tree. */
    data class CheckingSharedTree(
        val purpose: CutoverPurpose,
    ) : HomeCutoverState

    /** SAF backup picker / restore in progress. */
    data class RestorePicker(
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
    ) : HomeCutoverState

    /** Another installed package holds a live owner lock. */
    data class BlockedByLiveOwner(
        val purpose: CutoverPurpose,
        val pending: PendingPowerAction =
            PendingPowerAction.AdoptExisting,
    ) : HomeCutoverState

    /** Stale/uninstalled owner; takeover needs confirmation. */
    data class TakeoverOffered(
        val purpose: CutoverPurpose,
        val pending: PendingPowerAction =
            PendingPowerAction.AdoptExisting,
    ) : HomeCutoverState

    /** Unreadable lock; takeover needs confirmation. */
    data class CorruptLockOffered(
        val purpose: CutoverPurpose,
        val pending: PendingPowerAction =
            PendingPowerAction.AdoptExisting,
    ) : HomeCutoverState

    /**
     * Private -> Power switch where a shared tree with config
     * already exists: keep it or overwrite it (backup first).
     */
    data object SwitchChoiceRequired : HomeCutoverState

    /**
     * Overwrite chosen; the backup prompt is on screen. The
     * copy cannot start until the prompt is answered.
     */
    data object AwaitingBackupPrompt : HomeCutoverState

    /**
     * A Power write (claim/adopt/copy) is ready but gated on
     * a fresh lock observation gathered immediately before it.
     */
    data class AwaitingClaimRecheck(
        val purpose: CutoverPurpose,
        val pending: PendingPowerAction,
    ) : HomeCutoverState

    /** Copying the private tree into the shared tree. */
    data class CopyingToShared(
        val pending: PendingPowerAction =
            PendingPowerAction.CopyIntoEmpty,
    ) : HomeCutoverState

    data object ActivePrivate : HomeCutoverState

    /** Power active; [origin] says how it was entered. */
    data class ActivePower(
        val origin: CutoverPurpose = CutoverPurpose.RecordedPower,
    ) : HomeCutoverState

    /** Power tree visible but another package owns writes. */
    data class ReadOnlyForeignOwner(
        val origin: CutoverPurpose = CutoverPurpose.RecordedPower,
    ) : HomeCutoverState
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

    /**
     * Fresh tree+lock observation answering
     * [HomeCutoverEffect.RecheckOwnerLockBeforeClaim], gathered
     * immediately before the pending claim/adopt/copy.
     */
    data class OwnerLockRechecked(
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

    /**
     * Backup prompt answered: [backupTaken] records whether a
     * backup was actually made; either way the user confirmed
     * the overwrite may proceed.
     */
    data class BackupOverwriteConfirmed(
        val backupTaken: Boolean,
    ) : HomeCutoverEvent

    /** Backup prompt dismissed; back to keep/overwrite. */
    data object BackupOverwriteCancelled : HomeCutoverEvent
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

    /**
     * Re-stat the tree and lock immediately before the pending
     * claim/adopt/copy and answer with
     * [HomeCutoverEvent.OwnerLockRechecked].
     */
    data object RecheckOwnerLockBeforeClaim : HomeCutoverEffect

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
        // Even a resolver-verified Power tree re-checks the
        // lock at claim time: facts may be stale by the time
        // the caller acts on them.
        StorageResolutionKind.UsePower -> recheck(
            CutoverPurpose.RecordedPower,
            PendingPowerAction.ResumeRecordedPower,
        )
        StorageResolutionKind.CutoverChoiceRequired ->
            HomeCutoverTransition(
                HomeCutoverState.Undecided(ChoiceOrigin.FirstRun),
            )
        StorageResolutionKind.SharedTreeVanishedChoiceRequired ->
            HomeCutoverTransition(
                HomeCutoverState.Undecided(
                    ChoiceOrigin.SharedTreeVanished,
                ),
            )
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
                    PendingPowerAction.ResumeRecordedPower,
                ),
                listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            )
        StorageResolutionKind.TakeoverAvailable ->
            HomeCutoverTransition(
                HomeCutoverState.TakeoverOffered(
                    CutoverPurpose.RecordedPower,
                    PendingPowerAction.ResumeRecordedPower,
                ),
            )
        StorageResolutionKind.CorruptLockChoiceRequired ->
            HomeCutoverTransition(
                HomeCutoverState.CorruptLockOffered(
                    CutoverPurpose.RecordedPower,
                    PendingPowerAction.ResumeRecordedPower,
                ),
            )
    }

    fun transition(
        state: HomeCutoverState,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (state) {
        is HomeCutoverState.Undecided -> fromUndecided(state, event)
        is HomeCutoverState.AwaitingGrant ->
            fromAwaitingGrant(state, event)
        is HomeCutoverState.CheckingSharedTree ->
            fromChecking(state, event)
        is HomeCutoverState.RestorePicker ->
            fromRestorePicker(state, event)
        is HomeCutoverState.BlockedByLiveOwner ->
            fromBlocked(state, event)
        is HomeCutoverState.TakeoverOffered ->
            fromTakeoverOffered(
                state, state.purpose, state.pending, event,
            )
        is HomeCutoverState.CorruptLockOffered ->
            fromTakeoverOffered(
                state, state.purpose, state.pending, event,
            )
        HomeCutoverState.SwitchChoiceRequired ->
            fromSwitchChoice(event)
        HomeCutoverState.AwaitingBackupPrompt ->
            fromBackupPrompt(event)
        is HomeCutoverState.AwaitingClaimRecheck ->
            fromClaimRecheck(state, event)
        is HomeCutoverState.CopyingToShared ->
            fromCopying(state, event)
        HomeCutoverState.ActivePrivate -> fromActivePrivate(event)
        is HomeCutoverState.ActivePower ->
            fromActivePower(state, event)
        is HomeCutoverState.ReadOnlyForeignOwner ->
            fromReadOnly(state, event)
    }

    private fun stay(
        state: HomeCutoverState,
    ): HomeCutoverTransition = HomeCutoverTransition(state)

    /** Enter the claim-time recheck gate for [pending]. */
    private fun recheck(
        purpose: CutoverPurpose,
        pending: PendingPowerAction,
    ): HomeCutoverTransition = HomeCutoverTransition(
        HomeCutoverState.AwaitingClaimRecheck(purpose, pending),
        listOf(HomeCutoverEffect.RecheckOwnerLockBeforeClaim),
    )

    private fun fromUndecided(
        state: HomeCutoverState.Undecided,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.ChooseStartFresh -> HomeCutoverTransition(
            HomeCutoverState.ActivePrivate,
            listOf(HomeCutoverEffect.SeedStarterPrivate),
        )
        HomeCutoverEvent.ChooseRestore -> HomeCutoverTransition(
            HomeCutoverState.RestorePicker(state.origin),
            listOf(HomeCutoverEffect.LaunchRestorePicker),
        )
        HomeCutoverEvent.ChooseAdopt -> HomeCutoverTransition(
            HomeCutoverState.AwaitingGrant(CutoverPurpose.Adopt),
            listOf(HomeCutoverEffect.RequestAllFilesGrant),
        )
        else -> stay(state)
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
        val pending = if (purpose == CutoverPurpose.RecordedPower) {
            PendingPowerAction.ResumeRecordedPower
        } else {
            PendingPowerAction.AdoptExisting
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
        return lockGate(purpose, pending, event.ownerLock)
    }

    /**
     * Route a lock observation for [pending]: free locks go to
     * the claim-time recheck (never straight to the write),
     * live blocks, stale/corrupt offers takeover.
     */
    private fun lockGate(
        purpose: CutoverPurpose,
        pending: PendingPowerAction,
        lock: OwnerLockState,
    ): HomeCutoverTransition = when (lock) {
        OwnerLockState.Mine, OwnerLockState.Absent ->
            recheck(purpose, pending)
        OwnerLockState.OtherLive -> HomeCutoverTransition(
            HomeCutoverState.BlockedByLiveOwner(purpose, pending),
            listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
        )
        OwnerLockState.OtherStale,
        OwnerLockState.OtherUninstalled,
        -> HomeCutoverTransition(
            HomeCutoverState.TakeoverOffered(purpose, pending),
        )
        OwnerLockState.Corrupt -> HomeCutoverTransition(
            HomeCutoverState.CorruptLockOffered(purpose, pending),
        )
    }

    private fun fromClaimRecheck(
        state: HomeCutoverState.AwaitingClaimRecheck,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition {
        if (event !is HomeCutoverEvent.OwnerLockRechecked) {
            return when (event) {
                HomeCutoverEvent.BackToChoice ->
                    HomeCutoverTransition(
                        backTarget(state.purpose),
                    )
                else -> stay(state)
            }
        }
        val copying = state.pending in setOf(
            PendingPowerAction.CopyIntoEmpty,
            PendingPowerAction.CopyOverExisting,
        )
        val treePresent = event.tree in setOf(
            SharedTreeState.Present,
            SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
        )
        if (!copying && !treePresent) {
            // The tree vanished between check and claim: no
            // adoption, no claim, back with a notice.
            return HomeCutoverTransition(
                backTarget(state.purpose),
                listOf(
                    HomeCutoverEffect.ShowSharedTreeMissingNotice,
                ),
            )
        }
        if (copying && event.tree == SharedTreeState.NotChecked) {
            // No fresh observation, no copy. Stay gated; the
            // caller re-answers with a real check.
            return stay(state)
        }
        return when (event.ownerLock) {
            OwnerLockState.Mine, OwnerLockState.Absent ->
                releasePending(state)
            OwnerLockState.OtherLive -> HomeCutoverTransition(
                HomeCutoverState.BlockedByLiveOwner(
                    state.purpose,
                    state.pending,
                ),
                listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            )
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
            -> HomeCutoverTransition(
                HomeCutoverState.TakeoverOffered(
                    state.purpose,
                    state.pending,
                ),
            )
            OwnerLockState.Corrupt -> HomeCutoverTransition(
                HomeCutoverState.CorruptLockOffered(
                    state.purpose,
                    state.pending,
                ),
            )
        }
    }

    /** The recheck passed: perform the pending write. */
    private fun releasePending(
        state: HomeCutoverState.AwaitingClaimRecheck,
    ): HomeCutoverTransition = when (state.pending) {
        PendingPowerAction.CopyIntoEmpty,
        PendingPowerAction.CopyOverExisting,
        -> HomeCutoverTransition(
            HomeCutoverState.CopyingToShared(state.pending),
            listOf(HomeCutoverEffect.CopyPrivateToShared),
        )
        PendingPowerAction.ResumeRecordedPower ->
            HomeCutoverTransition(
                HomeCutoverState.ActivePower(state.purpose),
                listOf(HomeCutoverEffect.ClaimOwnerLock),
            )
        PendingPowerAction.AdoptExisting,
        PendingPowerAction.KeepExisting,
        -> HomeCutoverTransition(
            HomeCutoverState.ActivePower(state.purpose),
            listOf(
                HomeCutoverEffect.AdoptSharedTree,
                HomeCutoverEffect.ClaimOwnerLock,
            ),
        )
    }

    private fun fromRestorePicker(
        state: HomeCutoverState.RestorePicker,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.RestoreSucceeded -> HomeCutoverTransition(
            HomeCutoverState.ActivePrivate,
            listOf(HomeCutoverEffect.RecordPrivateMode),
        )
        HomeCutoverEvent.RestoreFailed,
        HomeCutoverEvent.RestoreCancelled,
        -> stay(HomeCutoverState.Undecided(state.origin))
        else -> stay(state)
    }

    private fun fromBlocked(
        state: HomeCutoverState.BlockedByLiveOwner,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        // Re-checking is allowed (the other package may have
        // stopped). It re-enters the claim-time gate for the
        // same pending action, so a freed lock resumes exactly
        // what was blocked -- adopt, keep, copy or resume.
        HomeCutoverEvent.ChooseAdopt ->
            recheck(state.purpose, state.pending)
        HomeCutoverEvent.BackToChoice ->
            HomeCutoverTransition(backTarget(state.purpose))
        else -> stay(state)
    }

    private fun fromTakeoverOffered(
        state: HomeCutoverState,
        purpose: CutoverPurpose,
        pending: PendingPowerAction,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        // Confirmation does not write either: it re-enters the
        // claim-time gate, because the lock may have become
        // live again while the offer was on screen.
        HomeCutoverEvent.TakeoverConfirmed ->
            recheck(purpose, pending)
        HomeCutoverEvent.TakeoverDeclined,
        HomeCutoverEvent.BackToChoice,
        -> HomeCutoverTransition(backTarget(purpose))
        else -> stay(state)
    }

    private fun fromSwitchChoice(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.SwitchKeepSharedChosen -> recheck(
            CutoverPurpose.SwitchToPower,
            PendingPowerAction.KeepExisting,
        )
        // Prompt only. The copy waits for the prompt's answer
        // (and then for the claim-time recheck).
        HomeCutoverEvent.SwitchOverwriteChosen ->
            HomeCutoverTransition(
                HomeCutoverState.AwaitingBackupPrompt,
                listOf(
                    HomeCutoverEffect.PromptBackupBeforeOverwrite,
                ),
            )
        HomeCutoverEvent.SwitchCancelled,
        HomeCutoverEvent.BackToChoice,
        -> stay(HomeCutoverState.ActivePrivate)
        else -> stay(HomeCutoverState.SwitchChoiceRequired)
    }

    private fun fromBackupPrompt(
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.BackupOverwriteConfirmed -> recheck(
            CutoverPurpose.SwitchToPower,
            PendingPowerAction.CopyOverExisting,
        )
        HomeCutoverEvent.BackupOverwriteCancelled,
        HomeCutoverEvent.SwitchCancelled,
        HomeCutoverEvent.BackToChoice,
        -> stay(HomeCutoverState.SwitchChoiceRequired)
        else -> stay(HomeCutoverState.AwaitingBackupPrompt)
    }

    private fun fromCopying(
        state: HomeCutoverState.CopyingToShared,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        // A finished copy still claims through the gate: the
        // lock may have been taken while copying.
        HomeCutoverEvent.CopySucceeded -> recheck(
            CutoverPurpose.SwitchToPower,
            PendingPowerAction.KeepExisting,
        )
        // A failed copy leaves Private active and untouched;
        // the shared side is the caller's staged-copy problem
        // (BK-1/BK-2), never a reason to switch roots.
        HomeCutoverEvent.CopyFailed ->
            stay(HomeCutoverState.ActivePrivate)
        else -> stay(state)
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
                    if (event.tree in setOf(
                            SharedTreeState.Absent,
                            SharedTreeState.Empty,
                        )
                    ) {
                        PendingPowerAction.CopyIntoEmpty
                    } else {
                        PendingPowerAction.KeepExisting
                    },
                ),
                listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            )
        }
        return when (event.tree) {
            // An empty/absent tree can still carry a stale or
            // corrupt lock (Empty means no config.json, not no
            // lock): copying over it is a takeover and needs
            // the same explicit confirmation as adoption. The
            // pending action keeps the confirmation honest --
            // confirming copies, it does not adopt emptiness.
            SharedTreeState.Absent, SharedTreeState.Empty ->
                lockGate(
                    CutoverPurpose.SwitchToPower,
                    PendingPowerAction.CopyIntoEmpty,
                    event.ownerLock,
                )
            SharedTreeState.Present, SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
            -> when (event.ownerLock) {
                OwnerLockState.OtherStale,
                OwnerLockState.OtherUninstalled,
                -> HomeCutoverTransition(
                    HomeCutoverState.TakeoverOffered(
                        CutoverPurpose.SwitchToPower,
                        PendingPowerAction.KeepExisting,
                    ),
                )
                OwnerLockState.Corrupt -> HomeCutoverTransition(
                    HomeCutoverState.CorruptLockOffered(
                        CutoverPurpose.SwitchToPower,
                        PendingPowerAction.KeepExisting,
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
        state: HomeCutoverState.ActivePower,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.WriteAttempted ->
            when (ownerWriteGate(event.ownerLock)) {
                OwnerWriteGate.Allow -> HomeCutoverTransition(
                    state,
                    listOf(
                        HomeCutoverEffect.AllowWrite,
                        HomeCutoverEffect.ClaimOwnerLock,
                    ),
                )
                OwnerWriteGate.AllowAndClaim ->
                    HomeCutoverTransition(
                        state,
                        listOf(
                            HomeCutoverEffect.ClaimOwnerLock,
                            HomeCutoverEffect.AllowWrite,
                        ),
                    )
                OwnerWriteGate.ReadOnly,
                OwnerWriteGate.TakeoverRequired,
                -> HomeCutoverTransition(
                    HomeCutoverState.ReadOnlyForeignOwner(
                        state.origin,
                    ),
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
                    state,
                    listOf(HomeCutoverEffect.ClaimOwnerLock),
                )
                OwnerWriteGate.ReadOnly,
                OwnerWriteGate.TakeoverRequired,
                -> HomeCutoverTransition(
                    HomeCutoverState.ReadOnlyForeignOwner(
                        state.origin,
                    ),
                    listOf(HomeCutoverEffect.ShowReadOnlyNotice),
                )
            }
        else -> stay(state)
    }

    private fun fromReadOnly(
        state: HomeCutoverState.ReadOnlyForeignOwner,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.WriteAttempted -> HomeCutoverTransition(
            state,
            listOf(HomeCutoverEffect.RefuseWrite),
        )
        is HomeCutoverEvent.LockRefreshDue ->
            when (event.ownerLock) {
                // Ownership came back (or the lock vanished):
                // resume through the claim-time gate.
                OwnerLockState.Mine, OwnerLockState.Absent ->
                    recheck(
                        state.origin,
                        PendingPowerAction.ResumeRecordedPower,
                    )
                OwnerLockState.OtherStale,
                OwnerLockState.OtherUninstalled,
                -> HomeCutoverTransition(
                    HomeCutoverState.TakeoverOffered(
                        state.origin,
                        PendingPowerAction.ResumeRecordedPower,
                    ),
                )
                OwnerLockState.OtherLive, OwnerLockState.Corrupt ->
                    stay(state)
            }
        HomeCutoverEvent.BackToChoice -> stay(
            HomeCutoverState.Undecided(
                if (state.origin == CutoverPurpose.SwitchToPower) {
                    ChoiceOrigin.FirstRun
                } else {
                    ChoiceOrigin.RecordedPower
                },
            ),
        )
        else -> stay(state)
    }

    /**
     * Where abandoning an arm lands: the first-run choice for
     * adopt, the recorded-power choice for recorded power, the
     * still-active Private mode for a settings switch.
     */
    private fun backTarget(
        purpose: CutoverPurpose,
    ): HomeCutoverState = when (purpose) {
        CutoverPurpose.Adopt ->
            HomeCutoverState.Undecided(ChoiceOrigin.FirstRun)
        CutoverPurpose.RecordedPower ->
            HomeCutoverState.Undecided(ChoiceOrigin.RecordedPower)
        CutoverPurpose.SwitchToPower ->
            HomeCutoverState.ActivePrivate
    }
}
