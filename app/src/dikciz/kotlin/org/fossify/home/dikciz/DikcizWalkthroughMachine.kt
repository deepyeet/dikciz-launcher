package org.fossify.home.dikciz

/**
 * P4-T4a: first-run introduction as a pure state machine
 * (NEXT-QUEUE-V3 §9.4). No Android imports, no I/O: the
 * screens (T4b) render [WalkthroughState], translate taps
 * and system results into [WalkthroughEvent], apply the
 * returned [WalkthroughEffect]s, and persist the next state
 * in private preferences — never in the home config, so a
 * restored backup cannot resurrect the introduction and a
 * killed process resumes in the same state.
 *
 * Caller contract, in order, for every transition:
 * 1. apply effects (writing the starter is fresh-install
 *    only and idempotent; it is emitted before any restore
 *    or adopt can have written a config, and never after),
 * 2. persist [WalkthroughTransition.next] (see
 *    [WalkthroughState.persistedValue]),
 * 3. render the next state.
 * Applying effects before persisting means a kill in between
 * replays the same transition on resume instead of losing
 * the starter write; the replay is safe because the starter
 * write is idempotent and no other effect exists yet.
 *
 * The transition function is total: an event that does not
 * apply in the current state (a double tap, a late restore
 * callback after Skip, anything in [WalkthroughState.Done])
 * leaves the state unchanged with no effects, instead of
 * throwing at a new user.
 */
internal enum class WalkthroughState {
    Welcome,
    Restore,
    Checklist,
    Adopt,
    Demo,
    Style,
    Done,
    ;

    /** Stable private-preference spelling; never rename. */
    val persistedValue: String
        get() = when (this) {
            Welcome -> "welcome"
            Restore -> "restore"
            Checklist -> "checklist"
            Adopt -> "adopt"
            Demo -> "demo"
            Style -> "style"
            Done -> "done"
        }

    companion object {
        /**
         * Absent progress (fresh install) starts at
         * [Welcome]. An unrecognised value — written by a
         * newer build, then downgraded — resolves to [Done]:
         * never re-show the introduction, and never emit a
         * starter write, over an existing home.
         */
        fun fromPersistedValue(value: String?): WalkthroughState =
            when (value) {
                null -> Welcome
                else -> entries.firstOrNull {
                    it.persistedValue == value
                } ?: Done
            }
    }
}

internal enum class WalkthroughEvent {
    StartFresh,
    RestoreBackup,
    AdoptFolder,

    /** Restore finished writing the restored config. */
    RestoreDone,

    /** Restore was cancelled; nothing was written. */
    RestoreCancelled,

    /** Restore failed; nothing was written. */
    RestoreFailed,

    /** Post-restore checklist confirmed. */
    ChecklistDone,

    /** Folder granted and validated as adoptable. */
    AdoptGrantedValid,

    /** Folder denied, or granted but not valid to adopt. */
    AdoptDeniedOrInvalid,

    DemoDone,
    StyleDone,

    /** Skip the introduction from wherever it stands. */
    Skip,
}

internal enum class WalkthroughEffect {
    /**
     * Write the §9.1 starter config. Emitted exactly on
     * Start fresh and on Skip before a restore/adopt has
     * completed — never before a restore the user asked
     * for, and never over a restored/adopted config.
     */
    WriteStarter,
}

/**
 * Facts the caller measures; the machine only decides.
 * [installedAppCount] gates the typo demo (§9.4: fewer
 * than [DikcizWalkthroughMachine.MINIMUM_APPS_FOR_DEMO]
 * installed apps, the demo is skipped). The caller must
 * also have a really-installed app to demo with; if that
 * app disappears while [WalkthroughState.Demo] is showing,
 * DemoDone and Skip both leave the state, so no extra
 * event is needed.
 */
internal data class WalkthroughContext(
    val installedAppCount: Int,
)

internal data class WalkthroughTransition(
    val next: WalkthroughState,
    val effects: Set<WalkthroughEffect> = emptySet(),
)

internal object DikcizWalkthroughMachine {

    const val MINIMUM_APPS_FOR_DEMO = 5

    fun transition(
        state: WalkthroughState,
        event: WalkthroughEvent,
        context: WalkthroughContext,
    ): WalkthroughTransition = when (state) {
        WalkthroughState.Welcome -> when (event) {
            WalkthroughEvent.StartFresh -> WalkthroughTransition(
                next = if (
                    context.installedAppCount >= MINIMUM_APPS_FOR_DEMO
                ) {
                    WalkthroughState.Demo
                } else {
                    WalkthroughState.Style
                },
                effects = setOf(WalkthroughEffect.WriteStarter),
            )
            WalkthroughEvent.RestoreBackup ->
                WalkthroughTransition(WalkthroughState.Restore)
            WalkthroughEvent.AdoptFolder ->
                WalkthroughTransition(WalkthroughState.Adopt)
            WalkthroughEvent.Skip -> doneWithStarter()
            else -> stay(state)
        }
        WalkthroughState.Restore -> when (event) {
            WalkthroughEvent.RestoreDone ->
                WalkthroughTransition(WalkthroughState.Checklist)
            WalkthroughEvent.RestoreCancelled,
            WalkthroughEvent.RestoreFailed,
            -> WalkthroughTransition(WalkthroughState.Welcome)
            // Skipping mid-restore abandons the restore
            // before it wrote anything (§9.4: cancelled or
            // failed writes nothing; a completed restore
            // lands in Checklist, where Skip differs).
            WalkthroughEvent.Skip -> doneWithStarter()
            else -> stay(state)
        }
        WalkthroughState.Checklist -> when (event) {
            WalkthroughEvent.ChecklistDone,
            // The restored config already exists: Skip here
            // must not write the starter over it.
            WalkthroughEvent.Skip,
            -> WalkthroughTransition(WalkthroughState.Done)
            else -> stay(state)
        }
        WalkthroughState.Adopt -> when (event) {
            WalkthroughEvent.AdoptGrantedValid ->
                WalkthroughTransition(WalkthroughState.Done)
            WalkthroughEvent.AdoptDeniedOrInvalid ->
                WalkthroughTransition(WalkthroughState.Welcome)
            WalkthroughEvent.Skip -> doneWithStarter()
            else -> stay(state)
        }
        WalkthroughState.Demo -> when (event) {
            WalkthroughEvent.DemoDone ->
                WalkthroughTransition(WalkthroughState.Style)
            // Starter was written on Start fresh; Skip from
            // here finishes without writing it again.
            WalkthroughEvent.Skip ->
                WalkthroughTransition(WalkthroughState.Done)
            else -> stay(state)
        }
        WalkthroughState.Style -> when (event) {
            WalkthroughEvent.StyleDone,
            WalkthroughEvent.Skip,
            -> WalkthroughTransition(WalkthroughState.Done)
            else -> stay(state)
        }
        WalkthroughState.Done -> stay(state)
    }

    private fun doneWithStarter() = WalkthroughTransition(
        next = WalkthroughState.Done,
        effects = setOf(WalkthroughEffect.WriteStarter),
    )

    private fun stay(state: WalkthroughState) =
        WalkthroughTransition(state)
}
