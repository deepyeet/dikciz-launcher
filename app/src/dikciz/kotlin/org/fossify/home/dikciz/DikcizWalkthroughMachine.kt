package org.fossify.home.dikciz

/**
 * P4-T4a: first-run introduction as a pure state machine
 * (NEXT-QUEUE-V3 §9.4). No Android imports, no I/O: the
 * screens (T4b) render [WalkthroughState], translate taps
 * and system results into [WalkthroughEvent], apply the
 * returned [WalkthroughEffect]s in order, and persist
 * progress in private preferences — never in the home
 * config, so a restored backup cannot resurrect the
 * introduction and a killed process resumes reconciled
 * (see [DikcizWalkthroughMachine.resume]).
 *
 * Caller contract, in order, for every transition:
 * 1. apply any cancel effect and wait for quiescence
 *    (see [WalkthroughEffect.CancelInflightRestore]);
 * 2. persist the transition's intent
 *    ([WalkthroughTransition.intent]) if it has one;
 * 3. apply [WalkthroughEffect.WriteStarter] conditionally
 *    (create-if-absent, below);
 * 4. persist [WalkthroughTransition.next] as progress and
 *    clear the intent;
 * 5. render the next state.
 * The order is Welcome, Home app, Try the search, Look,
 * Grouping (DW-8).
 * No configuration is written until the introduction ends,
 * so Back is free on every step and a step's choices are
 * held privately until that one write.
 *
 * Persisting intent before the starter write, and making
 * that write conditional, is what makes every kill window
 * replay-safe: resume re-applies a pending starter write
 * only while no config exists, so it can neither lose the
 * starter (kill before the write) nor overwrite a config
 * that appeared meanwhile (kill after the write, or a
 * restore/adopt that completed in the window).
 *
 * [WalkthroughContext.existingConfig] must be measured
 * before anything loads-or-creates the home config: the
 * config store creates the bundled starter on load when
 * the file is absent, which would make the fact always
 * true and the introduction unreachable. It is also the
 * fact that keeps an existing user out entirely: absent
 * progress with an existing config is [WalkthroughState.Done],
 * never [WalkthroughState.Welcome] over their home.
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
    HomeApp,
    Demo,
    Style,
    Taxonomy,
    Done,
    ;

    /** Stable private-preference spelling; never rename. */
    val persistedValue: String
        get() = when (this) {
            Welcome -> "welcome"
            Restore -> "restore"
            Checklist -> "checklist"
            Adopt -> "adopt"
            HomeApp -> "home-app"
            Demo -> "demo"
            Style -> "style"
            Taxonomy -> "taxonomy"
            Done -> "done"
        }

    companion object {
        /**
         * Absent progress starts at [Welcome] only on a
         * genuinely fresh install (no config yet); absent
         * progress over an existing config is an existing
         * user upgrading, and resolves to [Done]. An
         * unrecognised value — written by a newer build,
         * then downgraded — also resolves to [Done]: never
         * re-show the introduction, and never emit a
         * starter write, over an existing home.
         */
        fun fromPersistedValue(
            value: String?,
            existingConfig: Boolean,
        ): WalkthroughState = when (value) {
            null -> if (existingConfig) Done else Welcome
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

    /** The Home app step is answered: set, or later. */
    HomeAppDone,
    DemoDone,
    StyleDone,

    /** The app grouping step is answered. */
    TaxonomyDone,

    /** One step back on the Home app, search, Look and grouping steps. */
    Back,

    /** Skip the introduction from wherever it stands. */
    Skip,
}

internal enum class WalkthroughEffect {
    /**
     * Cancel the in-flight restore and wait until it can
     * no longer write anything (quiescence) before any
     * later effect runs. Emitted, first, on Skip from
     * [WalkthroughState.Restore]. A restore that completes
     * despite the cancel has written a config, so the
     * conditional [WriteStarter] after it no-ops and the
     * restored home is kept; a late restore callback after
     * the cancel must be dropped by the caller (generation
     * token), never translated into an event.
     */
    CancelInflightRestore,

    /**
     * Same contract as [CancelInflightRestore] for the
     * in-flight adopt: cancel, quiesce, drop late grant
     * callbacks, then later effects may run.
     */
    CancelInflightAdopt,

    /**
     * Write the §9.1 starter config, conditionally: only
     * if no home config exists at apply time, checked and
     * written atomically under the configuration lock
     * (create-if-absent). If a config already exists —
     * starter already written before a kill, restore or
     * adopt completed meanwhile, existing user — this is
     * a no-op, never an overwrite. The machine also
     * suppresses it whenever the measured
     * [WalkthroughContext.existingConfig] is already true;
     * the apply-time condition covers the race between
     * measuring and writing.
     */
    WriteStarter,
}

/**
 * Facts the caller measures; the machine only decides.
 * [installedAppCount] gates the typo demo (§9.4: fewer
 * than [DikcizWalkthroughMachine.MINIMUM_APPS_FOR_DEMO]
 * installed apps, the search step is omitted). The caller must
 * also have a really-installed app to demo with; if that
 * app disappears while [WalkthroughState.Demo] is showing,
 * DemoDone and Skip both leave the state, so no extra
 * event is needed. [existingConfig] is whether a home
 * config file already exists, measured before any
 * load-or-create (see the file contract).
 */
internal data class WalkthroughContext(
    val installedAppCount: Int,
    val existingConfig: Boolean,
)

/**
 * A starter-writing transition the caller has committed
 * to but may not have applied yet, persisted before the
 * write so a kill in between replays instead of losing
 * or duplicating it. [next] is where progress lands once
 * the conditional write has been applied (or found a
 * config already present).
 */
internal data class WalkthroughIntent(
    val next: WalkthroughState,
) {
    /** Stable private-preference spelling; never rename. */
    val persistedValue: String
        get() = "$INTENT_PREFIX${next.persistedValue}"

    companion object {
        private const val INTENT_PREFIX = "write-starter:"

        /**
         * Absent intent is null. An unrecognised intent
         * (newer build, downgrade) is also null: resume
         * then reconciles from progress and the config
         * fact alone, which never writes a starter over
         * an existing config.
         */
        fun fromPersistedValue(value: String?): WalkthroughIntent? {
            if (value == null || !value.startsWith(INTENT_PREFIX)) {
                return null
            }
            val state = WalkthroughState.entries.firstOrNull {
                it.persistedValue == value.removePrefix(INTENT_PREFIX)
            } ?: return null
            return WalkthroughIntent(state)
        }
    }
}

internal data class WalkthroughTransition(
    val next: WalkthroughState,
    /** Ordered: cancel/quiesce always precedes the write. */
    val effects: List<WalkthroughEffect> = emptyList(),
) {
    /**
     * Intent to persist before applying [effects], or
     * null when the transition writes no starter and the
     * caller persists [next] directly. Derived, so the
     * intent can never disagree with the effects.
     */
    val intent: WalkthroughIntent?
        get() = if (WalkthroughEffect.WriteStarter in effects) {
            WalkthroughIntent(next)
        } else {
            null
        }
}

internal object DikcizWalkthroughMachine {

    const val MINIMUM_APPS_FOR_DEMO = 5

    fun transition(
        state: WalkthroughState,
        event: WalkthroughEvent,
        context: WalkthroughContext,
    ): WalkthroughTransition {
        val result = when (state) {
            WalkthroughState.Welcome -> when (event) {
                WalkthroughEvent.StartFresh ->
                    WalkthroughTransition(WalkthroughState.HomeApp)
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
                // Skipping mid-restore abandons the restore:
                // cancel and quiesce it first, then the
                // conditional starter write (a restore that
                // completed despite the cancel keeps its
                // config; the write no-ops over it).
                WalkthroughEvent.Skip -> WalkthroughTransition(
                    next = WalkthroughState.Done,
                    effects = listOf(
                        WalkthroughEffect.CancelInflightRestore,
                        WalkthroughEffect.WriteStarter,
                    ),
                )
                else -> stay(state)
            }
            WalkthroughState.Checklist -> when (event) {
                WalkthroughEvent.ChecklistDone,
                // The restored config already exists: Skip
                // here must not write the starter over it.
                WalkthroughEvent.Skip,
                -> WalkthroughTransition(WalkthroughState.Done)
                else -> stay(state)
            }
            WalkthroughState.Adopt -> when (event) {
                WalkthroughEvent.AdoptGrantedValid ->
                    WalkthroughTransition(WalkthroughState.Done)
                WalkthroughEvent.AdoptDeniedOrInvalid ->
                    WalkthroughTransition(WalkthroughState.Welcome)
                WalkthroughEvent.Skip -> WalkthroughTransition(
                    next = WalkthroughState.Done,
                    effects = listOf(
                        WalkthroughEffect.CancelInflightAdopt,
                        WalkthroughEffect.WriteStarter,
                    ),
                )
                else -> stay(state)
            }
            WalkthroughState.HomeApp -> when (event) {
                WalkthroughEvent.HomeAppDone ->
                    WalkthroughTransition(searchOrLook(context))
                WalkthroughEvent.Back ->
                    WalkthroughTransition(WalkthroughState.Welcome)
                WalkthroughEvent.Skip -> doneWithStarter()
                else -> stay(state)
            }
            WalkthroughState.Demo -> when (event) {
                WalkthroughEvent.DemoDone ->
                    WalkthroughTransition(WalkthroughState.Style)
                WalkthroughEvent.Back ->
                    WalkthroughTransition(WalkthroughState.HomeApp)
                WalkthroughEvent.Skip -> doneWithStarter()
                else -> stay(state)
            }
            WalkthroughState.Style -> when (event) {
                WalkthroughEvent.StyleDone ->
                    WalkthroughTransition(WalkthroughState.Taxonomy)
                WalkthroughEvent.Skip -> doneWithStarter()
                WalkthroughEvent.Back -> WalkthroughTransition(
                    if (searchOrLook(context) == WalkthroughState.Demo) {
                        WalkthroughState.Demo
                    } else {
                        WalkthroughState.HomeApp
                    },
                )
                else -> stay(state)
            }
            // Skip drops any grouping choice held so far:
            // the caller clears it, and the starter falls
            // back to the purpose grouping.
            WalkthroughState.Taxonomy -> when (event) {
                WalkthroughEvent.TaxonomyDone,
                WalkthroughEvent.Skip,
                -> doneWithStarter()
                WalkthroughEvent.Back ->
                    WalkthroughTransition(WalkthroughState.Style)
                else -> stay(state)
            }
            WalkthroughState.Done -> stay(state)
        }
        // Conditional at decision time too: a config that
        // already exists suppresses the starter write (and
        // therefore the intent) entirely. Cancel effects
        // stay: an in-flight restore/adopt must still be
        // quiesced before Done is persisted over it.
        return if (context.existingConfig) {
            result.copy(
                effects = result.effects.filter {
                    it != WalkthroughEffect.WriteStarter
                },
            )
        } else {
            result
        }
    }

    /**
     * Where a (re)launch lands, reconciling persisted
     * progress, a possibly-unapplied [intent], and the
     * measured [existingConfig] fact. The caller applies
     * the returned effects (conditional starter write
     * only), then persists [WalkthroughTransition.next]
     * and clears any intent, then renders.
     *
     * Kill windows this closes:
     * - intent persisted, starter not yet written, no
     *   config: replay the conditional write, land in the
     *   intent's next state (starter not lost);
     * - intent persisted, starter already written (config
     *   exists): no second write, land in next;
     * - intent persisted, restore/adopt completed in the
     *   window (config exists): starter suppressed, the
     *   restored/adopted config is kept;
     * - restore wrote its config but Checklist was never
     *   persisted: [WalkthroughState.Restore] over an
     *   existing config reconciles to Checklist, so Skip
     *   from there cannot write over the restored home;
     * - adopt likewise reconciles to Done;
     * - absent progress over an existing config (existing
     *   user, or starter written before any progress):
     *   Done, introduction never shown over their home.
     *
     * Resuming in Restore/Adopt with no config means the
     * in-flight operation died with the process: the
     * screen re-prompts (picker / grant) rather than
     * assuming work is still running. Home app, search, Look
     * and grouping expect no config: it is written when they
     * end.
     * Checklist with no config means the restored home is
     * gone; restart at Welcome instead of finishing over
     * nothing.
     */
    fun resume(
        persistedProgress: String?,
        intent: WalkthroughIntent?,
        existingConfig: Boolean,
    ): WalkthroughTransition {
        if (intent != null) {
            return WalkthroughTransition(
                next = intent.next,
                effects = if (existingConfig) {
                    emptyList()
                } else {
                    listOf(WalkthroughEffect.WriteStarter)
                },
            )
        }
        val state = WalkthroughState.fromPersistedValue(
            persistedProgress,
            existingConfig,
        )
        val reconciled = when {
            state == WalkthroughState.Welcome && existingConfig ->
                WalkthroughState.Done
            state == WalkthroughState.Restore && existingConfig ->
                WalkthroughState.Checklist
            state == WalkthroughState.Adopt && existingConfig ->
                WalkthroughState.Done
            state == WalkthroughState.Checklist && !existingConfig ->
                WalkthroughState.Welcome
            else -> state
        }
        return WalkthroughTransition(reconciled)
    }

    /** The search step needs enough installed apps to search. */
    private fun searchOrLook(context: WalkthroughContext) =
        if (context.installedAppCount >= MINIMUM_APPS_FOR_DEMO) {
            WalkthroughState.Demo
        } else {
            WalkthroughState.Style
        }

    private fun doneWithStarter() = WalkthroughTransition(
        next = WalkthroughState.Done,
        effects = listOf(WalkthroughEffect.WriteStarter),
    )

    private fun stay(state: WalkthroughState) =
        WalkthroughTransition(state)
}
