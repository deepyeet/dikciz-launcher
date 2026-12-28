package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiChoice
import org.fossify.home.dikciz.ui.UiField
import org.fossify.home.dikciz.ui.UiMode
import org.fossify.home.dikciz.ui.UiModeTiles
import org.fossify.home.dikciz.ui.UiPage
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.UiStepDots
import org.fossify.home.dikciz.ui.UiTheme
import org.fossify.home.dikciz.ui.UiTypeRole
import org.fossify.home.dikciz.ui.applyUiType
import org.fossify.home.dikciz.ui.uiDp
import org.fossify.home.dikciz.ui.uiSectionHeading
import org.json.JSONObject

/**
 * P4-T4b introduction screens over the T4a machine, and
 * P4-T6 restricted-settings help.
 *
 * Shown only on a genuinely fresh install: progress in
 * private preferences (never the config, so a restored
 * backup cannot resurrect it), existing config measured
 * before any load-or-create, and the home load deferred
 * until the walkthrough resolves — the starter is
 * written only when the introduction ends, never before
 * a restore, and conditionally (create-if-absent) so it
 * can never overwrite a restored or adopted home.
 * Existing users resolve to Done and never see this
 * unless they ask for "Introduction again".
 */
internal object DikcizWalkthroughStore {
    private const val PREFS = "walkthrough"
    private const val KEY_PROGRESS = "progress"
    private const val KEY_INTENT = "intent"
    private const val KEY_ADOPT_REQUESTED = "adoptRequested"
    private const val KEY_LOOK_MODE = "lookMode"
    private const val KEY_LOOK_THEME = "lookTheme"
    private const val KEY_TAXONOMY = "taxonomy"
    private const val KEY_ORGANIZE_PENDING = "organizePending"

    fun progress(context: Context): String? =
        prefs(context).getString(KEY_PROGRESS, null)

    fun intent(context: Context): WalkthroughIntent? =
        WalkthroughIntent.fromPersistedValue(
            prefs(context).getString(KEY_INTENT, null),
        )

    // Lint: commit is the point (N1 durability).
    @SuppressLint("ApplySharedPref")
    fun persistIntent(context: Context, intent: WalkthroughIntent) {
        // N1: durable before the starter write, as the
        // machine contract assumes; apply() could lose
        // the intent in a kill window.
        prefs(context).edit()
            .putString(KEY_INTENT, intent.persistedValue)
            .commit()
    }

    @SuppressLint("ApplySharedPref")
    fun persistProgress(
        context: Context,
        state: WalkthroughState,
    ) {
        val previous = prefs(context).getString(KEY_PROGRESS, null)
        val editor = prefs(context).edit()
            .putString(KEY_PROGRESS, state.persistedValue)
            .remove(KEY_INTENT)
            .remove(KEY_ADOPT_REQUESTED)
        if (state == WalkthroughState.Done) {
            editor.remove(KEY_LOOK_MODE).remove(KEY_LOOK_THEME).remove(KEY_TAXONOMY)
            // Only an introduction that was really shown: an existing install records Done with nothing before it.
            if (previous != null && previous != WalkthroughState.Done.persistedValue) {
                DikcizHomeReminder.startClock(editor, DikcizHomeRole.isHeld(context))
            }
        }
        editor.commit()
    }

    /** The Look step's choices, held here until the introduction writes the Home. */
    fun lookMode(context: Context): UiMode? =
        prefs(context).getString(KEY_LOOK_MODE, null)?.let(UiMode::fromPersistedValue)

    fun lookTheme(context: Context): String? = prefs(context).getString(KEY_LOOK_THEME, null)

    @SuppressLint("ApplySharedPref")
    fun persistLookMode(context: Context, mode: UiMode) {
        prefs(context).edit().putString(KEY_LOOK_MODE, mode.persistedValue).commit()
    }

    @SuppressLint("ApplySharedPref")
    fun persistLookTheme(context: Context, themeID: String) {
        prefs(context).edit().putString(KEY_LOOK_THEME, themeID).commit()
    }

    /** The grouping step's choice, held like the look until the Home is written. */
    fun taxonomy(context: Context): DikcizTaxonomyAxis? =
        prefs(context).getString(KEY_TAXONOMY, null)?.let(DikcizTaxonomyAxis::fromPersistedValue)

    @SuppressLint("ApplySharedPref")
    fun persistTaxonomy(context: Context, axis: DikcizTaxonomyAxis) {
        prefs(context).edit().putString(KEY_TAXONOMY, axis.persistedValue).commit()
    }

    /** Skip takes the default grouping, whatever was tapped before it. */
    @SuppressLint("ApplySharedPref")
    fun clearTaxonomy(context: Context) {
        prefs(context).edit().remove(KEY_TAXONOMY).commit()
    }

    /**
     * Set when a Home is written from the fresh starter, cleared
     * once its installed apps were filed. Survives a killed
     * process; never part of the configuration or a backup.
     */
    fun freshOrganizeRequested(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ORGANIZE_PENDING, false)

    @SuppressLint("ApplySharedPref")
    fun requestFreshOrganize(context: Context) {
        prefs(context).edit().putBoolean(KEY_ORGANIZE_PENDING, true).commit()
    }

    @SuppressLint("ApplySharedPref")
    fun clearFreshOrganize(context: Context) {
        prefs(context).edit().remove(KEY_ORGANIZE_PENDING).commit()
    }

    /** Set while the owner is in Android's file access screen for adopting a folder. */
    fun adoptRequested(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ADOPT_REQUESTED, false)

    @SuppressLint("ApplySharedPref")
    fun persistAdoptRequested(context: Context, requested: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADOPT_REQUESTED, requested).commit()
    }

    fun preferences(context: Context): SharedPreferences = prefs(context)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Restore quiescence gate (SURF-P4 review B2). The
 * machine contract requires cancel + quiescence before
 * later effects: a Skip/Cancel tapped while the worker
 * restore is in flight is queued, never applied, until
 * the worker settles — so a late restore can no longer
 * overwrite the fresh starter Skip just wrote, and a
 * double Restore tap cannot queue a second restore.
 * Pure and process-global, so an activity recreated
 * mid-restore still sees the flight and re-registers
 * the settle listener instead of re-enabling Skip.
 */
internal enum class WalkthroughRestoreExit {
    Skip,
    Cancel,
}

internal class DikcizWalkthroughRestoreGate {
    var inFlight: Boolean = false
        private set
    private var pendingExit: WalkthroughRestoreExit? = null

    /** True when this tap owns the one restore flight. */
    fun tryStart(): Boolean {
        if (inFlight) return false
        inFlight = true
        pendingExit = null
        return true
    }

    /**
     * True when the exit may apply now (nothing in
     * flight); false when it is queued until settle.
     */
    fun requestExit(exit: WalkthroughRestoreExit): Boolean {
        if (!inFlight) return true
        pendingExit = exit
        return false
    }

    /** Worker settled: clears the flight, returns queue. */
    fun complete(): WalkthroughRestoreExit? {
        inFlight = false
        val pending = pendingExit
        pendingExit = null
        return pending
    }
}

internal object DikcizWalkthroughRestore {
    val gate = DikcizWalkthroughRestoreGate()

    /**
     * Settle callback of the currently rendered Restore
     * screen (main thread only). Replaced on every
     * render, so a recreated activity receives the
     * completion its predecessor started.
     */
    var onSettled: (
        (Exception?, WalkthroughRestoreExit?) -> Unit
    )? = null

    const val PICK_REQUEST_CODE = 7802

    /** The file chosen in Android's picker; this process only. */
    var picked: Uri? = null

    /** Typed passphrase kept across the picker round trip; memory only, never written anywhere. */
    var passphraseDraft: String = ""

    /** The opened file's contents, shown before Restore; null while the file and password are asked for. */
    var preview: JSONObject? = null

    /** The worker in flight is only looking inside the file, nothing can have been written. */
    var previewing = false

    /** What the finished restore left to set up; this process only. */
    var result: JSONObject? = null

    fun forget() {
        picked = null
        passphraseDraft = ""
        preview = null
        previewing = false
        result = null
        onSettled = null
    }
}

private val walkthroughWorker =
    Executors.newSingleThreadExecutor { task ->
        Thread(task, "dikciz-walkthrough").apply {
            isDaemon = true
        }
    }

/** What the introduction keeps in memory only. */
internal object DikcizIntroduction {
    /** The answers from Android that belong to the introduction. */
    val REQUEST_CODES = setOf(DikcizWalkthroughRestore.PICK_REQUEST_CODE, DikcizHomeRole.REQUEST_CODE)

    /** The page of "Introduction again" while it shows. The replay records nothing. */
    var replayPage: WeakReference<Dialog>? = null

    /** What was typed into the search step, kept when the screen is drawn again. */
    var searchDraft = ""

    /** Android came back from the Home app question without making Frecency the Home app. */
    var homeRefused = false

    /** The adopt screen shows the steps for a greyed-out switch. */
    var adoptHelp = false

    fun reset() {
        replayPage = null
        searchDraft = ""
        homeRefused = false
        adoptHelp = false
    }
}

/** Back from a step that asked Android for something: the Home app question or the file picker. */
internal fun DikcizHomeActivity.onIntroductionResult(requestCode: Int, resultCode: Int, data: Intent?) {
    when (requestCode) {
        DikcizWalkthroughRestore.PICK_REQUEST_CODE -> onRestoreFilePicked(resultCode, data)
        DikcizHomeRole.REQUEST_CODE -> onHomeRoleAnswered()
    }
}

private fun DikcizHomeActivity.onHomeRoleAnswered() {
    // What Android now says, not the result code, which differs between phones.
    val held = DikcizHomeRole.isHeld(this)
    DikcizIntroduction.homeRefused = !held
    val step = WalkthroughState.HomeApp
    when {
        DikcizIntroduction.replayPage?.get()?.isShowing == true ->
            if (held) replayEvent(step, WalkthroughEvent.HomeAppDone) else renderWalkthrough(step, replay = true)
        homeConfiguration == null && DikcizWalkthroughStore.progress(this) == step.persistedValue ->
            if (held) walkthroughEvent(step, WalkthroughEvent.HomeAppDone) else renderWalkthrough(step)
        !held -> DikcizMessages.show(this, R.string.dikciz_intro_home_refused, long = true)
    }
}

/** Back on Home: finish a pending adoption, else offer the Home app card when it is due. */
internal fun DikcizHomeActivity.onHomeResumed() {
    if (resolvePendingAdopt()) return
    mainHandler.post { if (!isFinishing && !isDestroyed && isActivityResumed) showHomeAppNoticeIfDue() }
}

/**
 * True when the introduction is showing and the caller
 * must defer the home load. Completion recreates the
 * activity, which then loads normally with progress Done.
 */
internal fun DikcizHomeActivity.maybeShowWalkthrough(): Boolean {
    if (isSafeMode || homeConfiguration != null) return false
    // A restore killed half way is finished (or rolled back) before its home is measured; while it cannot be, the
    // normal load reports it and nothing is seeded over it.
    runCatching { DikcizBackups.recover(applicationContext) }
    if (DikcizBackups.blocksConfiguration(applicationContext)) return false
    if (resolvePendingAdopt()) return true
    val existing = homeConfigStore.hasExistingConfiguration()
    val resumed = DikcizWalkthroughMachine.resume(
        DikcizWalkthroughStore.progress(this),
        DikcizWalkthroughStore.intent(this),
        existing,
    )
    applyWalkthroughTransition(resumed, render = false)
    if (resumed.next == WalkthroughState.Done) return false
    renderWalkthrough(resumed.next)
    return true
}

private fun DikcizHomeActivity.walkthroughContext() =
    WalkthroughContext(
        installedAppCount = launchableApps().size,
        existingConfig =
            homeConfigStore.hasExistingConfiguration(),
    )

internal fun DikcizHomeActivity.walkthroughEvent(
    state: WalkthroughState,
    event: WalkthroughEvent,
) {
    if (event == WalkthroughEvent.Skip) DikcizWalkthroughStore.clearTaxonomy(this)
    val transition = DikcizWalkthroughMachine.transition(
        state, event, walkthroughContext(),
    )
    applyWalkthroughTransition(transition, render = true)
}

private fun DikcizHomeActivity.applyWalkthroughTransition(
    transition: WalkthroughTransition,
    render: Boolean,
) {
    // Caller contract (T4a): cancel/quiesce, persist
    // intent, conditional starter write, persist
    // progress, render.
    // Cancel effects are already quiesced by the caller:
    // Skip/Cancel during a restore flight queue in
    // DikcizWalkthroughRestoreGate and only reach this
    // transition after the worker settles (B2). Adopt
    // has no in-flight work in this UI.
    for (effect in transition.effects) {
        when (effect) {
            WalkthroughEffect.CancelInflightRestore,
            WalkthroughEffect.CancelInflightAdopt,
            WalkthroughEffect.WriteStarter,
            -> Unit
        }
    }
    transition.intent?.let {
        DikcizWalkthroughStore.persistIntent(this, it)
    }
    if (WalkthroughEffect.WriteStarter in transition.effects) {
        // N2: surface a failed starter write instead of
        // swallowing it; Done -> recreate -> load-or-create
        // still seeds, so progress may advance.
        runCatching {
            homeConfigStore.writeFreshStarterIfAbsent { withChosenTaxonomy(withChosenLook(it)) }
        }.onFailure {
            DikcizMessages.show(this, R.string.dikciz_p4_walkthrough_starter_failed, long = true)
        }
    }
    DikcizWalkthroughStore.persistProgress(this, transition.next)
    if (!render) return
    if (transition.next == WalkthroughState.Done) {
        recreate()
    } else {
        renderWalkthrough(transition.next)
    }
}

/** "Introduction again": the same screens over a Home that stays as it is. Nothing is recorded. */
internal fun DikcizHomeActivity.showIntroductionAgain() {
    DikcizIntroduction.reset()
    renderWalkthrough(WalkthroughState.Welcome, replay = true)
}

private fun DikcizHomeActivity.replayEvent(state: WalkthroughState, event: WalkthroughEvent) {
    // An existing configuration, so the machine writes nothing; progress is not persisted either.
    val next = DikcizWalkthroughMachine.transition(
        state, event, walkthroughContext().copy(existingConfig = true),
    ).next
    // Grouping belongs to a new Home only: regrouping an existing one goes through Settings → Apps, which shows
    // what would move before anything does.
    if (next == WalkthroughState.Done || next == WalkthroughState.Taxonomy) {
        closeIntroductionAgain()
    } else {
        renderWalkthrough(next, replay = true)
    }
}

private fun DikcizHomeActivity.closeIntroductionAgain() {
    DikcizIntroduction.reset()
    activeDialog?.dismiss()
    activeDialog = null
}

/** The body of one introduction screen: sentences and fields, then the verbs at the bottom. */
internal class IntroScreen(private val context: Context, private val body: LinearLayout) {
    val verbs = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val side = uiDp(UiSize.SCREEN_MARGIN_DP)
        setPadding(side, uiDp(UiSize.spacingDp[3]), side, uiDp(UiSize.spacingDp[3]))
    }

    fun sentence(sentence: CharSequence): TextView = TextView(context).apply {
        text = sentence
        applyUiType(UiTypeRole.Row, color = UiTheme.current.onSurface)
        maxLines = Int.MAX_VALUE
        ellipsize = null
        add(this)
    }

    /** [inset] false for kit rows, which bring their own margin. */
    fun add(view: View, inset: Boolean = true) {
        val side = if (inset) context.uiDp(UiSize.SCREEN_MARGIN_DP) else 0
        body.addView(
            view,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply {
                    marginStart = side
                    marginEnd = side
                    topMargin = context.uiDp(UiSize.spacingDp[2])
                },
        )
    }

    fun verb(label: Int, kind: UiButtonKind, action: () -> Unit): UiButton {
        val button = UiButton.create(context, context.getString(label), kind, onClick = action)
        verbs.addView(
            button,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = context.uiDp(UiSize.spacingDp[1]) },
        )
        return button
    }
}

/**
 * One full introduction screen from the kit: Back, step dots and Skip on top, then the title and [build]'s body, with
 * its verbs at the bottom. A null [onBack] is the first screen: no arrow, and system Back stays on it. A screen with a
 * field to type into sets [pinVerbs], so the keyboard pushes the verbs up instead of covering them.
 */
internal fun DikcizHomeActivity.showIntroScreen(
    title: CharSequence,
    onSkip: () -> Unit,
    onBack: (() -> Unit)?,
    step: Pair<Int, Int>? = null,
    pinVerbs: Boolean = false,
    build: IntroScreen.() -> Unit,
): UiPage {
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val screen = IntroScreen(this, body)
    screen.add(
        TextView(this).apply {
            text = title
            applyUiType(UiTypeRole.Title, color = UiTheme.current.onSurface)
            maxLines = Int.MAX_VALUE
            ellipsize = null
            ViewCompat.setAccessibilityHeading(this, true)
        },
    )
    screen.build()
    val column = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (!pinVerbs) addView(screen.verbs)
    }
    val dots = if (step == null) {
        View(this)
    } else {
        UiStepDots(this).configure(
            step.first,
            step.second,
            getString(R.string.dikciz_intro_step, step.first + 1, step.second),
        )
    }
    val page = UiPage(
        context = this,
        title = title,
        content = column,
        backLabel = getString(R.string.dikciz_settings_back),
        closeLabel = getString(R.string.dikciz_p4_walkthrough_skip),
        headerCenter = dots,
        closeText = true,
    )
    page.scrollView.isFillViewport = true
    if (pinVerbs) page.pinBelowScroll(screen.verbs)
    page.closeButton.setOnClickListener { onSkip() }
    page.backButton.visibility = if (onBack == null) View.INVISIBLE else View.VISIBLE
    page.onBack = onBack ?: {}
    activeDialog?.dismiss()
    activeDialog = page
    page.show()
    return page
}

/** Position among the main steps; the restore and adopt side screens have no dots. */
private fun DikcizHomeActivity.introStep(state: WalkthroughState, replay: Boolean = false): Pair<Int, Int>? {
    val steps = listOfNotNull(
        WalkthroughState.Welcome,
        WalkthroughState.HomeApp,
        WalkthroughState.Demo.takeIf {
            launchableApps().size >= DikcizWalkthroughMachine.MINIMUM_APPS_FOR_DEMO
        },
        WalkthroughState.Style,
        WalkthroughState.Taxonomy.takeIf { !replay },
    )
    val index = steps.indexOf(state)
    return if (index < 0) null else index to steps.size
}

/** The fresh starter, or during a replay the owner's own configuration. */
private fun DikcizHomeActivity.introConfiguration(replay: Boolean): HomeConfiguration =
    homeConfiguration?.takeIf { replay }
        ?: withChosenLook(homeConfigStore.loadFreshStarterConfiguration())

/** Adds the Look step's choices to a configuration that is about to be written for the first time. */
private fun DikcizHomeActivity.withChosenLook(configuration: HomeConfiguration): HomeConfiguration {
    val themeID = DikcizWalkthroughStore.lookTheme(this)
    val theme = themeID?.let { id ->
        runCatching { dikcizThemeStore.loadCatalog().themes.firstOrNull { it.id == id } }.getOrNull()
    }
    val themed = theme?.let { configuration.applyTheme(it) } ?: configuration
    val mode = DikcizWalkthroughStore.lookMode(this) ?: return themed
    return themed.copy(appearance = themed.appearance.copy(mode = mode))
}

/** The grouping step's choice, for a Home that is about to be written for the first time. */
private fun DikcizHomeActivity.withChosenTaxonomy(configuration: HomeConfiguration): HomeConfiguration =
    DikcizStarter.applyTaxonomy(
        configuration,
        DikcizWalkthroughStore.taxonomy(this) ?: DikcizStarter.DEFAULT_TAXONOMY,
    )

/** Screens shown before any Home exists draw with the look chosen so far, System until then. */
private fun DikcizHomeActivity.installIntroTheme() {
    runCatching {
        val preview = introConfiguration(replay = false)
        activeTheme = resolveActiveTheme(preview)
        installUiTheme(preview)
    }
}

internal fun DikcizHomeActivity.renderWalkthrough(
    state: WalkthroughState,
    replay: Boolean = false,
) {
    if (!replay && homeConfiguration == null) installIntroTheme()
    val go: (WalkthroughEvent) -> Unit = { event ->
        if (replay) replayEvent(state, event) else walkthroughEvent(state, event)
    }
    val page = when (state) {
        WalkthroughState.Welcome -> renderWalkthroughWelcome(replay, go)
        WalkthroughState.Restore -> renderWalkthroughRestore(state)
        WalkthroughState.Checklist -> renderWalkthroughChecklist(go)
        WalkthroughState.Adopt -> renderWalkthroughAdopt(state)
        WalkthroughState.HomeApp -> renderWalkthroughHomeApp(replay, go)
        WalkthroughState.Demo -> renderWalkthroughSearch(replay, go)
        WalkthroughState.Style -> renderWalkthroughLook(replay, go)
        WalkthroughState.Taxonomy -> renderWalkthroughTaxonomy(go)
        WalkthroughState.Done -> null
    }
    if (replay && page != null) DikcizIntroduction.replayPage = WeakReference(page)
}

private fun DikcizHomeActivity.renderWalkthroughWelcome(
    replay: Boolean,
    go: (WalkthroughEvent) -> Unit,
) = showIntroScreen(
    title = getString(R.string.dikciz_p4_walkthrough_welcome_title),
    onSkip = { go(WalkthroughEvent.Skip) },
    onBack = if (replay) ({ closeIntroductionAgain() }) else null,
    step = introStep(WalkthroughState.Welcome, replay),
) {
    sentence(getString(R.string.dikciz_p4_walkthrough_welcome_body))
    verb(R.string.dikciz_p4_walkthrough_start_fresh, UiButtonKind.Filled) {
        go(WalkthroughEvent.StartFresh)
    }.minHeight = uiDp(UiSize.ICON_LARGE_DP)
    // A replay leaves the Home alone: restoring is under Backup, and there is no folder to take over.
    if (!replay) {
        verb(R.string.dikciz_p4_walkthrough_restore, UiButtonKind.Quiet) {
            go(WalkthroughEvent.RestoreBackup)
        }
        verb(R.string.dikciz_p4_walkthrough_adopt, UiButtonKind.Text) {
            DikcizIntroduction.adoptHelp = false
            go(WalkthroughEvent.AdoptFolder)
        }
    }
}

private fun DikcizHomeActivity.renderWalkthroughHomeApp(
    replay: Boolean,
    go: (WalkthroughEvent) -> Unit,
): UiPage {
    val held = DikcizHomeRole.isHeld(this)
    val noSetting = { DikcizMessages.show(this, R.string.dikciz_intro_home_no_setting, long = true) }
    return showIntroScreen(
        title = getString(R.string.dikciz_intro_home_title),
        onSkip = { go(WalkthroughEvent.Skip) },
        onBack = { go(WalkthroughEvent.Back) },
        step = introStep(WalkthroughState.HomeApp, replay),
    ) {
        if (held) {
            sentence(getString(R.string.dikciz_intro_home_held))
            verb(R.string.dikciz_intro_next, UiButtonKind.Filled) { go(WalkthroughEvent.HomeAppDone) }
        } else {
            sentence(getString(R.string.dikciz_intro_home_body))
            if (DikcizIntroduction.homeRefused) sentence(getString(R.string.dikciz_intro_home_refused))
            verb(R.string.dikciz_intro_home_choose, UiButtonKind.Filled) {
                if (!DikcizHomeRole.request(this@renderWalkthroughHomeApp)) noSetting()
            }
            if (DikcizIntroduction.homeRefused) {
                verb(R.string.dikciz_intro_home_settings, UiButtonKind.Quiet) {
                    if (!DikcizHomeRole.openSettings(this@renderWalkthroughHomeApp)) noSetting()
                }
            }
            verb(R.string.dikciz_intro_home_later, UiButtonKind.Text) { go(WalkthroughEvent.HomeAppDone) }
        }
    }
}

private fun DikcizHomeActivity.renderWalkthroughSearch(
    replay: Boolean,
    go: (WalkthroughEvent) -> Unit,
): UiPage? {
    val apps = launchableApps()
    val demo = DikcizTrySearch.pick(apps)
        ?.takeIf { apps.size >= DikcizWalkthroughMachine.MINIMUM_APPS_FOR_DEMO }
    if (demo == null) {
        // Apps were removed since the step was chosen.
        go(WalkthroughEvent.DemoDone)
        return null
    }
    return showIntroScreen(
        title = getString(R.string.dikciz_p4_walkthrough_demo_title),
        onSkip = { go(WalkthroughEvent.Skip) },
        onBack = { go(WalkthroughEvent.Back) },
        step = introStep(WalkthroughState.Demo, replay),
        pinVerbs = true,
    ) {
        sentence(getString(R.string.dikciz_p4_walkthrough_demo_body, demo.typed))
        val field = UiField(this@renderWalkthroughSearch).configure(
            label = getString(R.string.dikciz_p4_top_search_hint),
            value = DikcizIntroduction.searchDraft,
        )
        val results = LinearLayout(this@renderWalkthroughSearch).apply {
            orientation = LinearLayout.VERTICAL
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun show(query: String) {
            DikcizIntroduction.searchDraft = query
            results.removeAllViews()
            for (app in DikcizTrySearch.matches(apps, query)) {
                results.addView(introAppRow(app))
            }
            // With the keyboard up the page is short: bring what was found into view.
            results.post {
                if (results.childCount > 0) {
                    results.requestRectangleOnScreen(Rect(0, 0, results.width, results.height), true)
                }
            }
        }
        field.input.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) = show(s?.toString().orEmpty())
            },
        )
        show(DikcizIntroduction.searchDraft)
        add(field)
        add(results, inset = false)
        verb(R.string.dikciz_intro_next, UiButtonKind.Filled) { go(WalkthroughEvent.DemoDone) }
    }
}

/** A found app, shown only: opening it would leave the introduction. */
private fun DikcizHomeActivity.introAppRow(app: DikcizLaunchableApp): UiRow =
    UiRow(this).configure(
        title = app.label,
        iconDrawable = appIconCache.icon(app.component, uiDp(UiSize.ICON_LIST_DP)),
        iconSizeDp = UiSize.ICON_LIST_DP,
        readOnly = true,
    )

private fun DikcizHomeActivity.renderWalkthroughLook(
    replay: Boolean,
    go: (WalkthroughEvent) -> Unit,
): UiPage {
    val configuration = introConfiguration(replay)
    val marked = configuration.appearance.mode
        ?: if (configuration.selectedThemeID == null) {
            UiMode.System
        } else {
            UiTheme.markedMode(null, UiTheme.current.dark)
        }
    return showIntroScreen(
        title = getString(R.string.dikciz_p4_walkthrough_style_title),
        onSkip = { go(WalkthroughEvent.Skip) },
        onBack = { go(WalkthroughEvent.Back) },
        step = introStep(WalkthroughState.Style, replay),
    ) {
        sentence(getString(R.string.dikciz_p4_walkthrough_style_body))
        add(
            UiModeTiles(this@renderWalkthroughLook).configure(
                options = listOf(
                    UiMode.System to getString(R.string.dikciz_settings_appearance_mode_system),
                    UiMode.Light to getString(R.string.dikciz_settings_appearance_mode_light),
                    UiMode.Dark to getString(R.string.dikciz_settings_appearance_mode_dark),
                ),
                selected = marked,
            ) { mode ->
                // Choosing what is already chosen writes nothing.
                if (mode != marked) chooseIntroMode(mode, replay)
            },
        )
        verb(R.string.dikciz_intro_more_themes, UiButtonKind.Quiet) { renderIntroThemes(replay, go) }
        // Look is the last page of a replay; a new install still chooses how apps are grouped.
        val label = if (replay) R.string.dikciz_p4_walkthrough_done else R.string.dikciz_intro_next
        verb(label, UiButtonKind.Filled) { go(WalkthroughEvent.StyleDone) }
    }
}

/** DW-8: how the app list is grouped. The choice is held privately until the introduction writes the Home. */
private fun DikcizHomeActivity.renderWalkthroughTaxonomy(go: (WalkthroughEvent) -> Unit): UiPage {
    val axes = DikcizTaxonomyAxis.entries
    val chosen = DikcizWalkthroughStore.taxonomy(this) ?: DikcizStarter.DEFAULT_TAXONOMY
    return showIntroScreen(
        title = getString(R.string.dikciz_taxonomy_intro_title),
        onSkip = { go(WalkthroughEvent.Skip) },
        onBack = { go(WalkthroughEvent.Back) },
        step = introStep(WalkthroughState.Taxonomy),
    ) {
        sentence(getString(R.string.dikciz_taxonomy_intro_body))
        val choice = UiChoice(this@renderWalkthroughTaxonomy)
        val options = axes.map { DikcizTaxonomyChoices.option(this@renderWalkthroughTaxonomy, it) }
        choice.configure(options, selected = setOf(axes.indexOf(chosen)), multiple = false) { index ->
            DikcizWalkthroughStore.persistTaxonomy(this@renderWalkthroughTaxonomy, axes[index])
            // Marks change in place: the page keeps its scroll position and TalkBack focus.
            choice.select(setOf(index))
        }
        add(choice, inset = false)
        verb(R.string.dikciz_p4_walkthrough_done, UiButtonKind.Filled) { go(WalkthroughEvent.TaxonomyDone) }
    }
}

private fun DikcizHomeActivity.chooseIntroMode(mode: UiMode, replay: Boolean) {
    if (replay) {
        updateConfiguration { it.copy(appearance = it.appearance.copy(mode = mode)) }
    } else {
        DikcizWalkthroughStore.persistLookMode(this, mode)
    }
    renderWalkthrough(WalkthroughState.Style, replay)
}

/** "More themes": the settings theme list as a page of the introduction. Every way out returns to Look. */
private fun DikcizHomeActivity.renderIntroThemes(replay: Boolean, go: (WalkthroughEvent) -> Unit) {
    val returnToStyle = { renderWalkthrough(WalkthroughState.Style, replay) }
    val configuration = introConfiguration(replay)
    val catalog = try {
        dikcizThemeStore.loadCatalog()
    } catch (exception: HomeConfigException) {
        dikcizLogger.error(
            DikcizHomeActivity.EVENT_THEME_CATALOGUE_LOAD_FAILED,
            mapOf(DikcizHomeActivity.FIELD_ERROR_CLASS to exception::class.java.simpleName),
        )
        DikcizMessages.show(this, R.string.dikciz_theme_catalogue_unavailable, long = true)
        return
    }
    val page = showIntroScreen(
        title = getString(R.string.dikciz_theme_picker_title),
        onSkip = { go(WalkthroughEvent.Skip) },
        onBack = returnToStyle,
    ) {
        add(
            buildThemeSheetContent(
                context = this@renderIntroThemes,
                themes = catalog.themes,
                rejectedThemes = catalog.rejectedThemes,
                selectedId = configuration.selectedThemeID,
                paletteForTheme = { theme -> resolvePreviewPalette(theme, configuration) },
                onPreview = {},
                onUse = { theme ->
                    if (replay) {
                        updateConfiguration { it.applyTheme(theme) }
                    } else {
                        DikcizWalkthroughStore.persistLookTheme(this@renderIntroThemes, theme.id)
                    }
                    returnToStyle()
                },
                onCancel = returnToStyle,
            ),
            inset = false,
        )
    }
    if (replay) DikcizIntroduction.replayPage = WeakReference(page)
}

private fun DikcizHomeActivity.renderWalkthroughChecklist(go: (WalkthroughEvent) -> Unit): UiPage =
    showIntroScreen(
        title = getString(R.string.dikciz_p4_walkthrough_checklist_title),
        onSkip = { go(WalkthroughEvent.Skip) },
        // The restored Home is written: there is no step to go back to.
        onBack = { go(WalkthroughEvent.ChecklistDone) },
    ) {
        sentence(getString(R.string.dikciz_p4_walkthrough_checklist_body))
        val result = DikcizWalkthroughRestore.result ?: JSONObject()
        DikcizBackupContents.tasks(
            this@renderWalkthroughChecklist, result, DikcizHomeRole.isHeld(this@renderWalkthroughChecklist),
        ).forEach { task ->
            val row = UiRow(this@renderWalkthroughChecklist).configure(
                title = task.label,
                trailing = UiRowTrailing.Arrow,
                onClick = {
                    when (task.id) {
                        DikcizBackupContents.TASK_ACCESS, DikcizBackupContents.TASK_HOME_APP ->
                            openBackupTask(task)
                        else -> {
                            // Settings are on Home: the introduction finishes first, then the place opens.
                            DikcizBackupScreens.openAfterIntroduction =
                                task.takeUnless { it.id == DikcizBackupContents.TASK_RECONNECT }
                            go(WalkthroughEvent.ChecklistDone)
                        }
                    }
                },
            )
            add(row, inset = false)
        }
        verb(R.string.dikciz_p4_walkthrough_checklist_done, UiButtonKind.Filled) {
            go(WalkthroughEvent.ChecklistDone)
        }
    }

private fun DikcizHomeActivity.renderWalkthroughRestore(
    state: WalkthroughState,
): UiPage {
    val preview = DikcizWalkthroughRestore.preview
    var passwordInput: EditText? = null
    lateinit var status: TextView
    var buttons: List<UiButton> = emptyList()
    fun setBusy(busy: Boolean, waiting: Boolean = false) {
        // Back and Skip stay usable: tapped mid-restore they wait for it to settle.
        buttons.forEach { it.isEnabled = !busy }
        passwordInput?.isEnabled = !busy
        status.text = when {
            !busy -> ""
            waiting -> getString(R.string.dikciz_p4_walkthrough_restore_waiting)
            DikcizWalkthroughRestore.previewing -> getString(R.string.dikciz_backup_decrypting)
            else -> getString(R.string.dikciz_p4_walkthrough_restore_working)
        }
        status.contentDescription = status.text
    }
    // B2: settle dispatch for this render. A queued
    // Skip applies only now, after quiescence; the
    // conditional starter then no-ops over a restore
    // that succeeded. A queued Cancel over a restore
    // that already wrote goes to the checklist, never
    // back to Welcome over the restored home.
    DikcizWalkthroughRestore.onSettled = { error, pending ->
        if (!isFinishing && !isDestroyed) {
            val looked = DikcizWalkthroughRestore.previewing
            DikcizWalkthroughRestore.previewing = false
            val wrote = !looked && error == null
            if (pending != null) DikcizWalkthroughRestore.preview = null
            when (pending) {
                WalkthroughRestoreExit.Skip -> walkthroughEvent(state, WalkthroughEvent.Skip)
                WalkthroughRestoreExit.Cancel -> walkthroughEvent(
                    state,
                    if (wrote) WalkthroughEvent.RestoreDone else WalkthroughEvent.RestoreCancelled,
                )
                null -> when {
                    wrote -> {
                        DikcizWalkthroughRestore.preview = null
                        walkthroughEvent(state, WalkthroughEvent.RestoreDone)
                    }
                    looked && error == null -> renderWalkthrough(state)
                    // The file stays chosen: only the password needs typing again.
                    looked -> {
                        setBusy(busy = false)
                        status.setTextColor(UiTheme.current.error)
                        status.text = DikcizBackupContents.errorMessage(
                            this, error!!, getString(R.string.dikciz_restore_unreadable),
                        )
                        status.contentDescription = status.text
                    }
                    else -> {
                        DikcizWalkthroughRestore.preview = null
                        DikcizMessages.show(this, R.string.dikciz_p4_walkthrough_restore_failed, long = true)
                        walkthroughEvent(state, WalkthroughEvent.RestoreFailed)
                    }
                }
            }
        }
    }
    fun requestExit(exit: WalkthroughRestoreExit) {
        // Leaving the screen forgets what was typed for the picker round trip.
        DikcizWalkthroughRestore.passphraseDraft = ""
        if (DikcizWalkthroughRestore.gate.requestExit(exit)) {
            DikcizWalkthroughRestore.preview = null
            walkthroughEvent(
                state,
                if (exit == WalkthroughRestoreExit.Skip) {
                    WalkthroughEvent.Skip
                } else {
                    WalkthroughEvent.RestoreCancelled
                },
            )
        } else {
            setBusy(busy = true, waiting = true)
        }
    }
    val page = showIntroScreen(
        title = getString(R.string.dikciz_p4_walkthrough_restore_title),
        onSkip = { requestExit(WalkthroughRestoreExit.Skip) },
        onBack = {
            // From the contents preview Back returns to the file and password.
            if (preview != null && !DikcizWalkthroughRestore.gate.inFlight) {
                DikcizWalkthroughRestore.preview = null
                renderWalkthrough(state)
            } else {
                requestExit(WalkthroughRestoreExit.Cancel)
            }
        },
    ) {
        if (preview == null) {
            sentence(getString(R.string.dikciz_restore_body))
            sentence(
                DikcizWalkthroughRestore.picked
                    ?.let { getString(R.string.dikciz_restore_chosen, displayName(it)) }
                    ?: getString(R.string.dikciz_restore_none),
            )
            val passphrase = UiField(this@renderWalkthroughRestore).configure(
                label = getString(R.string.dikciz_walkthrough_passphrase_hint),
                value = DikcizWalkthroughRestore.passphraseDraft,
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            )
            val input = passphrase.input
            passwordInput = input
            add(passphrase)
            add(showPasswordRow(input), inset = false)
            status = sentence("")
            buttons = listOf(
                verb(R.string.dikciz_restore_choose, UiButtonKind.Quiet) {
                    DikcizWalkthroughRestore.passphraseDraft = input.text.toString()
                    chooseRestoreFile()
                },
                verb(R.string.dikciz_backups_look, UiButtonKind.Filled) {
                    val source = DikcizWalkthroughRestore.picked
                    if (source == null) {
                        DikcizMessages.show(
                            this@renderWalkthroughRestore, R.string.dikciz_restore_pick_first, long = true,
                        )
                    } else {
                        openWalkthroughBackup(source, input.text.toString()) { setBusy(busy = true) }
                        DikcizWalkthroughRestore.passphraseDraft = ""
                    }
                },
            )
        } else {
            DikcizBackupContents.sections(this@renderWalkthroughRestore, preview).forEach { section ->
                section.heading?.let { add(uiSectionHeading(this@renderWalkthroughRestore, it), inset = false) }
                sentence(section.lines.joinToString("\n"))
            }
            status = sentence("")
            buttons = listOf(
                verb(R.string.dikciz_p4_walkthrough_restore_pick, UiButtonKind.Filled) {
                    startWalkthroughRestore(preview) { setBusy(busy = true) }
                },
            )
        }
    }
    status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    // Recreated mid-flight: stay busy until settle.
    if (DikcizWalkthroughRestore.gate.inFlight) {
        setBusy(busy = true)
    }
    return page
}

/** Shows what is typed; a passphrase stays out of automation snapshots either way. */
private fun DikcizHomeActivity.showPasswordRow(input: EditText): UiRow = UiRow(this).configure(
    title = getString(R.string.dikciz_backups_show_password),
    trailing = UiRowTrailing.Switch,
    onSwitchChanged = { shown ->
        val cursor = input.selectionEnd
        input.inputType = InputType.TYPE_CLASS_TEXT or if (shown) {
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        if (cursor >= 0) input.setSelection(cursor)
    },
)

private fun DikcizHomeActivity.openWalkthroughBackup(source: Uri, passphrase: String, onStarted: () -> Unit) {
    runRestoreWork(previewing = true, onStarted) {
        val bytes = contentResolver.openInputStream(source)?.use { DikcizBackupCodec.readBounded(it) }
            ?: DikcizNativeCommands.failure("backup_unreadable", getString(R.string.dikciz_restore_unreadable))
        DikcizWalkthroughRestore.preview =
            DikcizBackups.previewOwnerPick(applicationContext, bytes, passphrase.toCharArray())
    }
}

private fun DikcizHomeActivity.startWalkthroughRestore(preview: JSONObject, onStarted: () -> Unit) {
    runRestoreWork(previewing = false, onStarted) {
        DikcizWalkthroughRestore.result = DikcizUiCommands.execute(
            "walkthrough:restore",
            DikcizBackups.TYPE_RESTORE,
            JSONObject()
                .put("previewId", preview.getString("previewId"))
                .put("sha256", preview.getString("sha256"))
                .put("confirm", true)
                .put("activateAutomation", false),
        )
    }
}

// detekt: UI boundary - a failed look keeps the screen, a failed restore returns to Welcome; neither writes
@Suppress("TooGenericExceptionCaught")
private fun runRestoreWork(previewing: Boolean, onStarted: () -> Unit, work: () -> Unit) {
    if (!DikcizWalkthroughRestore.gate.tryStart()) return
    DikcizWalkthroughRestore.previewing = previewing
    onStarted()
    walkthroughWorker.execute {
        val error = try {
            work()
            null
        } catch (exception: Exception) {
            exception
        }
        // Main-looper dispatch, not the starting activity:
        // a recreated activity re-registers onSettled on
        // render and still receives this completion.
        Handler(Looper.getMainLooper()).post {
            val pending =
                DikcizWalkthroughRestore.gate.complete()
            DikcizWalkthroughRestore.onSettled
                ?.invoke(error, pending)
        }
    }
}

/** Android's file picker: needs no storage permission, and grants reading that one file. */
private fun DikcizHomeActivity.chooseRestoreFile() {
    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType("*/*")
    try {
        startActivityForResult(intent, DikcizWalkthroughRestore.PICK_REQUEST_CODE)
        // detekt: no file picker on this phone is told to the owner, nothing is written
    } catch (_: ActivityNotFoundException) {
        DikcizMessages.show(this, R.string.dikciz_restore_unreadable, long = true)
    }
}

/** The picker answered: remember the file and show the restore screen with it. */
internal fun DikcizHomeActivity.onRestoreFilePicked(resultCode: Int, data: Intent?) {
    val source = data?.data
    if (resultCode != Activity.RESULT_OK || source == null) return
    DikcizWalkthroughRestore.picked = source
    DikcizWalkthroughRestore.preview = null
    if (homeConfiguration == null &&
        DikcizWalkthroughStore.progress(this) == WalkthroughState.Restore.persistedValue
    ) {
        renderWalkthrough(WalkthroughState.Restore)
    }
}

private fun DikcizHomeActivity.displayName(source: Uri): String = runCatching {
    contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}.getOrNull() ?: source.lastPathSegment.orEmpty()

/**
 * P4-T6: Android's restricted-settings block for
 * sideloaded apps, explained where the gated features
 * live, with a direct path to App info. No permission
 * is requested here (ST-F3).
 */
internal fun DikcizHomeActivity.showRestrictedSettingsHelp() {
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_p4_restricted_title)
        .setMessage(R.string.dikciz_p4_restricted_body)
        .setPositiveButton(
            R.string.dikciz_p4_restricted_open_app_info,
        ) { _, _ -> openAppInfo() }
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    dialog.show()
}

internal fun DikcizHomeActivity.openAppInfo() {
    runCatching {
        startActivity(
            Intent(
                Settings
                    .ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName"),
            ),
        )
    }
}
