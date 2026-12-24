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
 * - Takeover confirmation is bound to the lock identity it
 *   was shown for: the recheck releases a stale/uninstalled/
 *   corrupt lock only when its identity still matches the
 *   confirmed one (non-live release); a different identity
 *   is a new owner and gets a fresh offer, a live lock
 *   blocks. Without an identity the release cannot be
 *   proved to be the confirmed lock, so it re-offers --
 *   callers must supply the fingerprint (package/pid/
 *   timestamp, or a hash of the corrupt file) on every
 *   observation event. This is what stops confirm ->
 *   recheck -> same stale lock -> offer looping forever.
 *   The same rule resolves an absent tree carrying a lock:
 *   unconfirmed it fails closed as corrupt, but confirming
 *   that identity and re-observing it resolves the pending
 *   action (copy into the absent tree, switch-choice into
 *   a copy recheck, adopt/resume/keep back with a missing
 *   notice, a lock gone live blocks) instead of re-offering
 *   the identical corrupt lock forever. An empty tree at
 *   recheck routes through the lock gate for non-copying
 *   actions exactly as at check time; only a free or
 *   confirmed lock on an empty tree is the missing verdict.
 * - A copy-into-empty that races a config appearing in the
 *   shared tree reroutes to the keep/overwrite switch
 *   choice; it never copies over a tree the user was not
 *   asked about. The same reroute applies when a switch
 *   takeover/block resolves: it lands on the choice, not
 *   on keep.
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

    /**
     * Switch: lock must clear first, then the keep/overwrite
     * choice. Resolving the lock must not silently pick keep.
     */
    SwitchChoice,
}

internal sealed interface HomeCutoverState {
    /** Three-way choice on screen; nothing seeded yet. */
    data class Undecided(
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
    ) : HomeCutoverState

    /** Waiting for the all-files-access grant decision. */
    data class AwaitingGrant(
        val purpose: CutoverPurpose,
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
    ) : HomeCutoverState

    /** Grant held; caller is checking the shared tree. */
    data class CheckingSharedTree(
        val purpose: CutoverPurpose,
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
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
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
        val lockIdentity: String? = null,
    ) : HomeCutoverState

    /**
     * Stale/uninstalled owner; takeover needs confirmation.
     * [lockIdentity] is the fingerprint confirmation binds to.
     */
    data class TakeoverOffered(
        val purpose: CutoverPurpose,
        val pending: PendingPowerAction =
            PendingPowerAction.AdoptExisting,
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
        val lockIdentity: String? = null,
    ) : HomeCutoverState

    /** Unreadable lock; takeover needs confirmation. */
    data class CorruptLockOffered(
        val purpose: CutoverPurpose,
        val pending: PendingPowerAction =
            PendingPowerAction.AdoptExisting,
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
        val lockIdentity: String? = null,
    ) : HomeCutoverState

    /**
     * Private -> Power switch where a shared tree with config
     * already exists: keep it or overwrite it (backup first).
     */
    data class SwitchChoiceRequired(
        /** Takeover already confirmed for this lock identity. */
        val confirmedTakeoverIdentity: String? = null,
    ) : HomeCutoverState

    /**
     * Overwrite chosen; the backup prompt is on screen. The
     * copy cannot start until the prompt is answered.
     */
    data class AwaitingBackupPrompt(
        val confirmedTakeoverIdentity: String? = null,
    ) : HomeCutoverState

    /**
     * A Power write (claim/adopt/copy) is ready but gated on
     * a fresh lock observation gathered immediately before it.
     */
    data class AwaitingClaimRecheck(
        val purpose: CutoverPurpose,
        val pending: PendingPowerAction,
        val origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
        /** Identity a takeover confirmation already approved. */
        val confirmedTakeoverIdentity: String? = null,
    ) : HomeCutoverState

    /** Copying the private tree into the shared tree. */
    data class CopyingToShared(
        val pending: PendingPowerAction =
            PendingPowerAction.CopyIntoEmpty,
        val confirmedTakeoverIdentity: String? = null,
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
        val lockIdentity: String? = null,
    ) : HomeCutoverEvent

    /**
     * Fresh tree+lock observation answering
     * [HomeCutoverEffect.RecheckOwnerLockBeforeClaim], gathered
     * immediately before the pending claim/adopt/copy.
     */
    data class OwnerLockRechecked(
        val tree: SharedTreeState,
        val ownerLock: OwnerLockState,
        val lockIdentity: String? = null,
    ) : HomeCutoverEvent

    data object TakeoverConfirmed : HomeCutoverEvent
    data object TakeoverDeclined : HomeCutoverEvent
    data object RestoreSucceeded : HomeCutoverEvent
    data object RestoreFailed : HomeCutoverEvent
    data object RestoreCancelled : HomeCutoverEvent

    /** A Power-mode write is about to happen; lock re-checked. */
    data class WriteAttempted(
        val ownerLock: OwnerLockState,
        val lockIdentity: String? = null,
    ) : HomeCutoverEvent

    /** Periodic lock refresh tick with the lock as observed. */
    data class LockRefreshDue(
        val ownerLock: OwnerLockState,
        val lockIdentity: String? = null,
    ) : HomeCutoverEvent

    /** Settings: switch Private -> Power (grant already held). */
    data class SwitchToPowerRequested(
        val tree: SharedTreeState,
        val ownerLock: OwnerLockState,
        val lockIdentity: String? = null,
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
            ChoiceOrigin.RecordedPower,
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
                    ChoiceOrigin.RecordedPower,
                ),
                listOf(HomeCutoverEffect.CheckSharedTree),
            )
        StorageResolutionKind.GrantRequiredForRecordedPower ->
            HomeCutoverTransition(
                HomeCutoverState.AwaitingGrant(
                    CutoverPurpose.RecordedPower,
                    ChoiceOrigin.RecordedPower,
                ),
                listOf(HomeCutoverEffect.RequestAllFilesGrant),
            )
        StorageResolutionKind.BlockedByLiveOwner ->
            HomeCutoverTransition(
                HomeCutoverState.BlockedByLiveOwner(
                    CutoverPurpose.RecordedPower,
                    PendingPowerAction.ResumeRecordedPower,
                    ChoiceOrigin.RecordedPower,
                    resolution.ownerLockIdentity,
                ),
                listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
            )
        StorageResolutionKind.TakeoverAvailable ->
            HomeCutoverTransition(
                HomeCutoverState.TakeoverOffered(
                    CutoverPurpose.RecordedPower,
                    PendingPowerAction.ResumeRecordedPower,
                    ChoiceOrigin.RecordedPower,
                    resolution.ownerLockIdentity,
                ),
            )
        StorageResolutionKind.CorruptLockChoiceRequired ->
            HomeCutoverTransition(
                HomeCutoverState.CorruptLockOffered(
                    CutoverPurpose.RecordedPower,
                    PendingPowerAction.ResumeRecordedPower,
                    ChoiceOrigin.RecordedPower,
                    resolution.ownerLockIdentity,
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
                state, state.purpose, state.pending,
                state.origin, state.lockIdentity, event,
            )
        is HomeCutoverState.CorruptLockOffered ->
            fromTakeoverOffered(
                state, state.purpose, state.pending,
                state.origin, state.lockIdentity, event,
            )
        is HomeCutoverState.SwitchChoiceRequired ->
            fromSwitchChoice(state, event)
        is HomeCutoverState.AwaitingBackupPrompt ->
            fromBackupPrompt(state, event)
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
        origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
        confirmedTakeoverIdentity: String? = null,
    ): HomeCutoverTransition = HomeCutoverTransition(
        HomeCutoverState.AwaitingClaimRecheck(
            purpose, pending, origin, confirmedTakeoverIdentity,
        ),
        listOf(HomeCutoverEffect.RecheckOwnerLockBeforeClaim),
    )

    private fun treePresent(tree: SharedTreeState): Boolean =
        tree in setOf(
            SharedTreeState.Present,
            SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
        )

    /** Lock classes a confirmed takeover may release. */
    private fun nonLive(lock: OwnerLockState): Boolean =
        lock in setOf(
            OwnerLockState.OtherStale,
            OwnerLockState.OtherUninstalled,
            OwnerLockState.Corrupt,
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
            HomeCutoverState.AwaitingGrant(
                CutoverPurpose.Adopt, state.origin,
            ),
            listOf(HomeCutoverEffect.RequestAllFilesGrant),
        )
        else -> stay(state)
    }

    private fun fromAwaitingGrant(
        state: HomeCutoverState.AwaitingGrant,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.GrantGranted -> HomeCutoverTransition(
            HomeCutoverState.CheckingSharedTree(
                state.purpose, state.origin,
            ),
            listOf(HomeCutoverEffect.CheckSharedTree),
        )
        HomeCutoverEvent.GrantDenied, HomeCutoverEvent.BackToChoice ->
            HomeCutoverTransition(
                backTarget(state.purpose, state.origin),
            )
        else -> stay(state)
    }

    private fun fromChecking(
        state: HomeCutoverState.CheckingSharedTree,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.SharedTreeObserved ->
            observed(state, event)
        HomeCutoverEvent.BackToChoice ->
            HomeCutoverTransition(
                backTarget(state.purpose, state.origin),
            )
        else -> stay(state)
    }

    private fun observed(
        state: HomeCutoverState.CheckingSharedTree,
        event: HomeCutoverEvent.SharedTreeObserved,
    ): HomeCutoverTransition {
        if (event.tree == SharedTreeState.NotChecked) {
            // Not an observation: re-emit the check instead of
            // treating unchecked as vanished or deadlocking.
            return HomeCutoverTransition(
                state,
                listOf(HomeCutoverEffect.CheckSharedTree),
            )
        }
        if (state.purpose == CutoverPurpose.SwitchToPower) {
            return switchRequested(
                HomeCutoverEvent.SwitchToPowerRequested(
                    event.tree,
                    event.ownerLock,
                    event.lockIdentity,
                ),
            )
        }
        val pending = if (
            state.purpose == CutoverPurpose.RecordedPower
        ) {
            PendingPowerAction.ResumeRecordedPower
        } else {
            PendingPowerAction.AdoptExisting
        }
        return observedTree(
            state.purpose, pending, state.origin,
            event.tree, event.ownerLock, event.lockIdentity,
        )
    }

    /**
     * Shared routing for an adopt/recorded observation.
     * Empty-tree lock consistency: an Empty tree can carry a
     * lock and routes blocked/takeover/corrupt exactly like
     * a present one; an Absent tree cannot carry any lock, so
     * a lock reported there is an inconsistent observation
     * and fails closed as corrupt (matching the resolver and
     * the switch arm). Only a free lock on an absent/empty
     * tree is the plain missing-tree outcome.
     */
    private fun observedTree(
        purpose: CutoverPurpose,
        pending: PendingPowerAction,
        origin: ChoiceOrigin,
        tree: SharedTreeState,
        lock: OwnerLockState,
        identity: String?,
    ): HomeCutoverTransition {
        if (tree == SharedTreeState.Absent &&
            lock != OwnerLockState.Absent
        ) {
            return HomeCutoverTransition(
                HomeCutoverState.CorruptLockOffered(
                    purpose, pending, origin, identity,
                ),
            )
        }
        if (!treePresent(tree)) {
            if (lock == OwnerLockState.Absent ||
                lock == OwnerLockState.Mine
            ) {
                return HomeCutoverTransition(
                    backTarget(purpose, origin, pending),
                    listOf(
                        HomeCutoverEffect
                            .ShowSharedTreeMissingNotice,
                    ),
                )
            }
            return lockGate(purpose, pending, origin, lock, identity)
        }
        return lockGate(purpose, pending, origin, lock, identity)
    }

    /**
     * Route a lock observation for [pending]: free locks go to
     * the claim-time recheck (never straight to the write),
     * live blocks, stale/corrupt offers takeover bound to
     * [identity].
     */
    private fun lockGate(
        purpose: CutoverPurpose,
        pending: PendingPowerAction,
        origin: ChoiceOrigin,
        lock: OwnerLockState,
        identity: String?,
    ): HomeCutoverTransition = when (lock) {
        OwnerLockState.Mine, OwnerLockState.Absent ->
            recheck(purpose, pending, origin)
        OwnerLockState.OtherLive -> HomeCutoverTransition(
            HomeCutoverState.BlockedByLiveOwner(
                purpose, pending, origin, identity,
            ),
            listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
        )
        OwnerLockState.OtherStale,
        OwnerLockState.OtherUninstalled,
        -> HomeCutoverTransition(
            HomeCutoverState.TakeoverOffered(
                purpose, pending, origin, identity,
            ),
        )
        OwnerLockState.Corrupt -> HomeCutoverTransition(
            HomeCutoverState.CorruptLockOffered(
                purpose, pending, origin, identity,
            ),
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
                        backTarget(
                            state.purpose, state.origin,
                            state.pending,
                        ),
                    )
                else -> stay(state)
            }
        }
        if (event.tree == SharedTreeState.NotChecked) {
            // No fresh observation, no write and no verdict:
            // stay gated and re-emit the recheck request so
            // the caller answers with a real check instead of
            // the gate deadlocking or reading unchecked as
            // vanished.
            return HomeCutoverTransition(
                state,
                listOf(
                    HomeCutoverEffect.RecheckOwnerLockBeforeClaim,
                ),
            )
        }
        val confirmed = state.confirmedTakeoverIdentity
        val confirmedIdentity = confirmed != null &&
            confirmed == event.lockIdentity
        val confirmedRelease = confirmedIdentity &&
            nonLive(event.ownerLock)
        val lockFree = event.ownerLock in setOf(
            OwnerLockState.Mine, OwnerLockState.Absent,
        )
        // An absent tree cannot carry a lock: inconsistent
        // observation, fail closed as corrupt in every arm --
        // but only until that exact lock identity is
        // confirmed. Re-offering the confirmed identity
        // would loop confirm -> recheck -> offer forever, so
        // a confirmed non-live (or mine) lock resolves the
        // pending action against the absent tree, and a
        // confirmed lock that has gone live blocks instead
        // of being offered for takeover.
        if (event.tree == SharedTreeState.Absent &&
            event.ownerLock != OwnerLockState.Absent
        ) {
            return when {
                confirmedIdentity &&
                    event.ownerLock ==
                    OwnerLockState.OtherLive ->
                    HomeCutoverTransition(
                        HomeCutoverState.BlockedByLiveOwner(
                            state.purpose, state.pending,
                            state.origin, event.lockIdentity,
                        ),
                        listOf(
                            HomeCutoverEffect
                                .ShowLiveOwnerNotice,
                        ),
                    )
                confirmedRelease ||
                    (confirmedIdentity &&
                        event.ownerLock ==
                        OwnerLockState.Mine) ->
                    resolveAbsentConfirmed(
                        state, event, confirmed,
                    )
                else -> HomeCutoverTransition(
                    HomeCutoverState.CorruptLockOffered(
                        state.purpose, state.pending,
                        state.origin, event.lockIdentity,
                    ),
                )
            }
        }
        // Copy-into-empty race: a config appeared after the
        // empty check. Reroute to the keep/overwrite choice
        // (through the lock gate for that choice) instead of
        // copying over a tree nobody was asked about.
        if (state.pending == PendingPowerAction.CopyIntoEmpty &&
            treePresent(event.tree)
        ) {
            return when {
                lockFree -> HomeCutoverTransition(
                    HomeCutoverState.SwitchChoiceRequired(),
                )
                confirmedRelease -> HomeCutoverTransition(
                    HomeCutoverState.SwitchChoiceRequired(
                        confirmed,
                    ),
                )
                else -> lockGate(
                    state.purpose,
                    PendingPowerAction.SwitchChoice,
                    state.origin,
                    event.ownerLock,
                    event.lockIdentity,
                )
            }
        }
        // Switch-choice race the other way: the tree vanished
        // while the lock was resolving; the switch now copies
        // into empty, through a fresh recheck for that write.
        if (state.pending == PendingPowerAction.SwitchChoice &&
            !treePresent(event.tree)
        ) {
            return when {
                lockFree -> recheck(
                    state.purpose,
                    PendingPowerAction.CopyIntoEmpty,
                    state.origin,
                )
                confirmedRelease -> recheck(
                    state.purpose,
                    PendingPowerAction.CopyIntoEmpty,
                    state.origin,
                    confirmed,
                )
                else -> lockGate(
                    state.purpose,
                    PendingPowerAction.CopyIntoEmpty,
                    state.origin,
                    event.ownerLock,
                    event.lockIdentity,
                )
            }
        }
        val copying = state.pending in setOf(
            PendingPowerAction.CopyIntoEmpty,
            PendingPowerAction.CopyOverExisting,
        )
        if (!copying &&
            state.pending != PendingPowerAction.SwitchChoice &&
            !treePresent(event.tree)
        ) {
            // Empty tree, non-copying action, unconfirmed
            // lock: route through the lock gate exactly as
            // the check-time observation does (live blocks,
            // stale/corrupt offers takeover) instead of
            // silently reading the lock away as a missing
            // tree. Confirming that offer rechecks into the
            // missing verdict below, so it cannot loop.
            if (event.tree == SharedTreeState.Empty &&
                !lockFree && !confirmedRelease
            ) {
                return lockGate(
                    state.purpose, state.pending, state.origin,
                    event.ownerLock, event.lockIdentity,
                )
            }
            // The tree vanished (or is empty) between check
            // and claim: no adoption, no claim, back with a
            // notice. A confirmed takeover of an empty tree
            // lands here too -- there is nothing to adopt or
            // resume, and the choice arms remain available.
            return HomeCutoverTransition(
                backTarget(
                    state.purpose, state.origin, state.pending,
                ),
                listOf(
                    HomeCutoverEffect.ShowSharedTreeMissingNotice,
                ),
            )
        }
        return when {
            lockFree -> releasePending(state, event, null)
            // Non-live release: the exact lock the user
            // confirmed taking over is still there and still
            // not live. Re-offering it would loop forever.
            confirmedRelease ->
                releasePending(state, event, confirmed)
            else -> lockGate(
                state.purpose, state.pending, state.origin,
                event.ownerLock, event.lockIdentity,
            )
        }
    }

    /**
     * Absent tree, confirmed lock identity, still non-live
     * (or mine): resolve instead of re-offering. Copying
     * actions copy into the absent tree (overwrite
     * downgrades to copy-into-empty in [releasePending]);
     * a switch choice becomes a copy into empty through
     * its own recheck; adopt/resume/keep have no tree to
     * act on and return with a missing notice.
     */
    private fun resolveAbsentConfirmed(
        state: HomeCutoverState.AwaitingClaimRecheck,
        event: HomeCutoverEvent.OwnerLockRechecked,
        confirmed: String?,
    ): HomeCutoverTransition = when (state.pending) {
        PendingPowerAction.CopyIntoEmpty,
        PendingPowerAction.CopyOverExisting,
        -> releasePending(state, event, confirmed)
        PendingPowerAction.SwitchChoice -> recheck(
            state.purpose,
            PendingPowerAction.CopyIntoEmpty,
            state.origin,
            confirmed,
        )
        PendingPowerAction.AdoptExisting,
        PendingPowerAction.ResumeRecordedPower,
        PendingPowerAction.KeepExisting,
        -> HomeCutoverTransition(
            backTarget(
                state.purpose, state.origin, state.pending,
            ),
            listOf(
                HomeCutoverEffect.ShowSharedTreeMissingNotice,
            ),
        )
    }

    /** The recheck passed: perform the pending write. */
    private fun releasePending(
        state: HomeCutoverState.AwaitingClaimRecheck,
        event: HomeCutoverEvent.OwnerLockRechecked,
        confirmed: String?,
    ): HomeCutoverTransition = when (state.pending) {
        PendingPowerAction.SwitchChoice -> HomeCutoverTransition(
            HomeCutoverState.SwitchChoiceRequired(confirmed),
        )
        PendingPowerAction.CopyIntoEmpty,
        PendingPowerAction.CopyOverExisting,
        -> HomeCutoverTransition(
            HomeCutoverState.CopyingToShared(
                // Overwrite chosen but the tree emptied in
                // the meantime: this is now a copy into
                // empty, and the state says so.
                if (treePresent(event.tree)) {
                    state.pending
                } else {
                    PendingPowerAction.CopyIntoEmpty
                },
                confirmed,
            ),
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
            recheck(state.purpose, state.pending, state.origin)
        HomeCutoverEvent.BackToChoice ->
            HomeCutoverTransition(
                backTarget(
                    state.purpose, state.origin, state.pending,
                ),
            )
        else -> stay(state)
    }

    private fun fromTakeoverOffered(
        state: HomeCutoverState,
        purpose: CutoverPurpose,
        pending: PendingPowerAction,
        origin: ChoiceOrigin,
        lockIdentity: String?,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        // Confirmation does not write either: it re-enters the
        // claim-time gate bound to the identity that was
        // shown, because the lock may have become live (or
        // become a different owner's) while the offer was on
        // screen. The same non-live identity releases there.
        HomeCutoverEvent.TakeoverConfirmed ->
            recheck(purpose, pending, origin, lockIdentity)
        HomeCutoverEvent.TakeoverDeclined,
        HomeCutoverEvent.BackToChoice,
        -> HomeCutoverTransition(
            backTarget(purpose, origin, pending),
        )
        else -> stay(state)
    }

    private fun fromSwitchChoice(
        state: HomeCutoverState.SwitchChoiceRequired,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        HomeCutoverEvent.SwitchKeepSharedChosen -> recheck(
            CutoverPurpose.SwitchToPower,
            PendingPowerAction.KeepExisting,
            confirmedTakeoverIdentity =
                state.confirmedTakeoverIdentity,
        )
        // Prompt only. The copy waits for the prompt's answer
        // (and then for the claim-time recheck).
        HomeCutoverEvent.SwitchOverwriteChosen ->
            HomeCutoverTransition(
                HomeCutoverState.AwaitingBackupPrompt(
                    state.confirmedTakeoverIdentity,
                ),
                listOf(
                    HomeCutoverEffect.PromptBackupBeforeOverwrite,
                ),
            )
        HomeCutoverEvent.SwitchCancelled,
        HomeCutoverEvent.BackToChoice,
        -> stay(HomeCutoverState.ActivePrivate)
        else -> stay(state)
    }

    private fun fromBackupPrompt(
        state: HomeCutoverState.AwaitingBackupPrompt,
        event: HomeCutoverEvent,
    ): HomeCutoverTransition = when (event) {
        is HomeCutoverEvent.BackupOverwriteConfirmed -> recheck(
            CutoverPurpose.SwitchToPower,
            PendingPowerAction.CopyOverExisting,
            confirmedTakeoverIdentity =
                state.confirmedTakeoverIdentity,
        )
        HomeCutoverEvent.BackupOverwriteCancelled,
        HomeCutoverEvent.SwitchCancelled,
        HomeCutoverEvent.BackToChoice,
        -> stay(
            HomeCutoverState.SwitchChoiceRequired(
                state.confirmedTakeoverIdentity,
            ),
        )
        else -> stay(state)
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
            confirmedTakeoverIdentity =
                state.confirmedTakeoverIdentity,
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
        if (event.tree == SharedTreeState.NotChecked) {
            // Caller must check under the grant first.
            return HomeCutoverTransition(
                HomeCutoverState.CheckingSharedTree(
                    CutoverPurpose.SwitchToPower,
                ),
                listOf(HomeCutoverEffect.CheckSharedTree),
            )
        }
        // Absent tree + any lock: inconsistent, corrupt in
        // every arm (resolver, adopt, recorded, switch).
        if (event.tree == SharedTreeState.Absent &&
            event.ownerLock != OwnerLockState.Absent
        ) {
            return HomeCutoverTransition(
                HomeCutoverState.CorruptLockOffered(
                    CutoverPurpose.SwitchToPower,
                    PendingPowerAction.CopyIntoEmpty,
                    lockIdentity = event.lockIdentity,
                ),
            )
        }
        return when (event.tree) {
            // An empty tree can still carry a stale or corrupt
            // lock (Empty means no config.json, not no lock):
            // copying over it is a takeover and needs the same
            // explicit confirmation as adoption. The pending
            // action keeps the confirmation honest --
            // confirming copies, it does not adopt emptiness.
            SharedTreeState.Absent, SharedTreeState.Empty ->
                lockGate(
                    CutoverPurpose.SwitchToPower,
                    PendingPowerAction.CopyIntoEmpty,
                    ChoiceOrigin.FirstRun,
                    event.ownerLock,
                    event.lockIdentity,
                )
            SharedTreeState.Present, SharedTreeState.BothPresent,
            SharedTreeState.LegacyOnly,
            -> when (event.ownerLock) {
                // A lock on an existing tree resolves to the
                // keep/overwrite choice, never silently to
                // keep: pending SwitchChoice carries that.
                OwnerLockState.OtherLive -> HomeCutoverTransition(
                    HomeCutoverState.BlockedByLiveOwner(
                        CutoverPurpose.SwitchToPower,
                        PendingPowerAction.SwitchChoice,
                        lockIdentity = event.lockIdentity,
                    ),
                    listOf(HomeCutoverEffect.ShowLiveOwnerNotice),
                )
                OwnerLockState.OtherStale,
                OwnerLockState.OtherUninstalled,
                -> HomeCutoverTransition(
                    HomeCutoverState.TakeoverOffered(
                        CutoverPurpose.SwitchToPower,
                        PendingPowerAction.SwitchChoice,
                        lockIdentity = event.lockIdentity,
                    ),
                )
                OwnerLockState.Corrupt -> HomeCutoverTransition(
                    HomeCutoverState.CorruptLockOffered(
                        CutoverPurpose.SwitchToPower,
                        PendingPowerAction.SwitchChoice,
                        lockIdentity = event.lockIdentity,
                    ),
                )
                else -> stay(HomeCutoverState.SwitchChoiceRequired())
            }
            SharedTreeState.NotChecked -> stay(
                HomeCutoverState.CheckingSharedTree(
                    CutoverPurpose.SwitchToPower,
                ),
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
                        ChoiceOrigin.RecordedPower,
                    )
                OwnerLockState.OtherStale,
                OwnerLockState.OtherUninstalled,
                -> HomeCutoverTransition(
                    HomeCutoverState.TakeoverOffered(
                        state.origin,
                        PendingPowerAction.ResumeRecordedPower,
                        ChoiceOrigin.RecordedPower,
                        event.lockIdentity,
                    ),
                )
                OwnerLockState.Corrupt -> HomeCutoverTransition(
                    HomeCutoverState.CorruptLockOffered(
                        state.origin,
                        PendingPowerAction.ResumeRecordedPower,
                        ChoiceOrigin.RecordedPower,
                        event.lockIdentity,
                    ),
                )
                OwnerLockState.OtherLive -> stay(state)
            }
        // Post-active origin: however Power was entered
        // (adopt, switch, recorded), it is the recorded mode
        // now, so leaving read-only lands on the
        // recorded-power choice -- never first-run, which
        // would pretend nothing was ever settled.
        HomeCutoverEvent.BackToChoice -> stay(
            HomeCutoverState.Undecided(
                ChoiceOrigin.RecordedPower,
            ),
        )
        else -> stay(state)
    }

    /**
     * Where abandoning an arm lands: the first-run choice for
     * adopt, the recorded-power choice for recorded power, the
     * still-active Private mode for a settings switch. The
     * pending action outranks the entry purpose for
     * [PendingPowerAction.ResumeRecordedPower]: Power was
     * already active and recorded however it was entered
     * (adopt, switch or recorded), so abandoning a resume --
     * declining its takeover, leaving its block, backing out
     * of its recheck, or finding its tree gone -- lands on
     * the recorded-power choice, never on ActivePrivate
     * (which would pretend the recorded mode is Private)
     * and never on first-run.
     */
    private fun backTarget(
        purpose: CutoverPurpose,
        origin: ChoiceOrigin = ChoiceOrigin.FirstRun,
        pending: PendingPowerAction? = null,
    ): HomeCutoverState =
        if (pending ==
            PendingPowerAction.ResumeRecordedPower
        ) {
            HomeCutoverState.Undecided(
                if (origin == ChoiceOrigin.SharedTreeVanished) {
                    origin
                } else {
                    ChoiceOrigin.RecordedPower
                },
            )
        } else {
            backTargetForPurpose(purpose, origin)
        }

    private fun backTargetForPurpose(
        purpose: CutoverPurpose,
        origin: ChoiceOrigin,
    ): HomeCutoverState = when (purpose) {
        // Adopt returns to the choice it came from: first-run,
        // vanished-tree or recorded-power origin preserved.
        CutoverPurpose.Adopt -> HomeCutoverState.Undecided(origin)
        CutoverPurpose.RecordedPower ->
            HomeCutoverState.Undecided(
                if (origin == ChoiceOrigin.SharedTreeVanished) {
                    origin
                } else {
                    ChoiceOrigin.RecordedPower
                },
            )
        CutoverPurpose.SwitchToPower ->
            HomeCutoverState.ActivePrivate
    }
}
