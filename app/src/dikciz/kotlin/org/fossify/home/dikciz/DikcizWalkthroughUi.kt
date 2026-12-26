package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors
import org.fossify.home.R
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
 * written only on Start fresh / Skip, never before a
 * restore, and conditionally (create-if-absent) so it
 * can never overwrite a restored or adopted home.
 * Existing users resolve to Done and never see this.
 */
internal object DikcizWalkthroughStore {
    private const val PREFS = "walkthrough"
    private const val KEY_PROGRESS = "progress"
    private const val KEY_INTENT = "intent"
    private const val KEY_ADOPT_REQUESTED = "adoptRequested"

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
        prefs(context).edit()
            .putString(KEY_PROGRESS, state.persistedValue)
            .remove(KEY_INTENT)
            .remove(KEY_ADOPT_REQUESTED)
            .commit()
    }

    /** Set while the owner is in Android's file access screen for adopting a folder. */
    fun adoptRequested(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ADOPT_REQUESTED, false)

    @SuppressLint("ApplySharedPref")
    fun persistAdoptRequested(context: Context, requested: Boolean) {
        prefs(context).edit().putBoolean(KEY_ADOPT_REQUESTED, requested).commit()
    }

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
}

private val walkthroughWorker =
    Executors.newSingleThreadExecutor { task ->
        Thread(task, "dikciz-walkthrough").apply {
            isDaemon = true
        }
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
            homeConfigStore.writeFreshStarterIfAbsent()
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

internal fun DikcizHomeActivity.walkthroughDialog(
    title: Int,
    body: String,
    buttons: List<Pair<Int, () -> Unit>>,
    extra: (LinearLayout) -> Unit = {},
): List<Button> {
    val created = mutableListOf<Button>()
    val form = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val padding = densityPixels(16)
        setPadding(padding, padding, padding, padding)
        addView(TextView(this@walkthroughDialog).apply {
            text = body
            contentDescription = body
        })
        extra(this)
        for ((label, action) in buttons) {
            val button = Button(this@walkthroughDialog).apply {
                text = getString(label)
                contentDescription = text
                isAllCaps = false
                setOnClickListener { action() }
            }
            created += button
            addView(button)
        }
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(title)
        .setView(ScrollView(this).apply { addView(form) })
        .setCancelable(false)
        .create()
    activeDialog?.dismiss()
    activeDialog = dialog
    dialog.show()
    return created
}

internal fun DikcizHomeActivity.renderWalkthrough(
    state: WalkthroughState,
) {
    when (state) {
        WalkthroughState.Welcome -> walkthroughDialog(
            R.string.dikciz_p4_walkthrough_welcome_title,
            getString(R.string.dikciz_p4_walkthrough_welcome_body),
            listOf(
                R.string.dikciz_p4_walkthrough_start_fresh to {
                    walkthroughEvent(
                        state, WalkthroughEvent.StartFresh,
                    )
                },
                R.string.dikciz_p4_walkthrough_restore to {
                    walkthroughEvent(
                        state, WalkthroughEvent.RestoreBackup,
                    )
                },
                R.string.dikciz_p4_walkthrough_adopt to {
                    walkthroughEvent(
                        state, WalkthroughEvent.AdoptFolder,
                    )
                },
                R.string.dikciz_p4_walkthrough_skip to {
                    walkthroughEvent(state, WalkthroughEvent.Skip)
                },
            ),
        )
        WalkthroughState.Restore -> renderWalkthroughRestore(state)
        WalkthroughState.Checklist -> walkthroughDialog(
            R.string.dikciz_p4_walkthrough_checklist_title,
            getString(
                R.string.dikciz_p4_walkthrough_checklist_body,
            ),
            listOf(
                R.string.dikciz_p4_walkthrough_checklist_done to {
                    walkthroughEvent(
                        state, WalkthroughEvent.ChecklistDone,
                    )
                },
                R.string.dikciz_p4_walkthrough_skip to {
                    walkthroughEvent(state, WalkthroughEvent.Skip)
                },
            ),
        )
        WalkthroughState.Adopt -> renderWalkthroughAdopt(state)
        WalkthroughState.Demo -> {
            val demoApp = launchableApps()
                .firstOrNull { it.label.length >= 4 }
            val label = demoApp?.label ?: "Settings"
            val typo = label.drop(1).lowercase()
            walkthroughDialog(
                R.string.dikciz_p4_walkthrough_demo_title,
                getString(
                    R.string.dikciz_p4_walkthrough_demo_body,
                    label, typo,
                ),
                listOf(
                    R.string.dikciz_p4_walkthrough_continue to {
                        walkthroughEvent(
                            state, WalkthroughEvent.DemoDone,
                        )
                    },
                    R.string.dikciz_p4_walkthrough_skip to {
                        walkthroughEvent(
                            state, WalkthroughEvent.Skip,
                        )
                    },
                ),
            )
        }
        WalkthroughState.Style -> walkthroughDialog(
            R.string.dikciz_p4_walkthrough_style_title,
            getString(R.string.dikciz_p4_walkthrough_style_body),
            listOf(
                R.string.dikciz_p4_walkthrough_style_theme to {
                    // Starter already written; theme applies
                    // to it and survives completion. B3: the
                    // picker must return here on every exit
                    // (apply, Close, Back) — loading the
                    // config disables maybeShowWalkthrough,
                    // so without this the walkthrough was
                    // abandoned over an unloaded home until
                    // the next cold start. Once-guard: apply
                    // and Back both dismiss and pop.
                    homeConfiguration = runCatching {
                        homeConfigStore.loadOrCreate()
                    }.getOrNull() ?: homeConfiguration
                    var returned = false
                    fun returnToStyle() {
                        if (returned || isFinishing ||
                            isDestroyed
                        ) {
                            return
                        }
                        returned = true
                        renderWalkthrough(state)
                    }
                    showThemePicker(
                        settingsBack = SettingsBack.To {
                            returnToStyle()
                        },
                        onDismiss = {
                            mainHandler.post {
                                if (activeDialog == null) {
                                    returnToStyle()
                                }
                            }
                        },
                    )
                },
                R.string.dikciz_p4_walkthrough_style_usage to {
                    runCatching {
                        startActivity(
                            Intent(
                                Settings
                                    .ACTION_USAGE_ACCESS_SETTINGS,
                            ),
                        )
                    }
                },
                R.string.dikciz_p4_restricted_button to {
                    showRestrictedSettingsHelp()
                },
                R.string.dikciz_p4_walkthrough_done to {
                    walkthroughEvent(
                        state, WalkthroughEvent.StyleDone,
                    )
                },
                R.string.dikciz_p4_walkthrough_skip to {
                    walkthroughEvent(state, WalkthroughEvent.Skip)
                },
            ),
        )
        WalkthroughState.Done -> Unit
    }
}

private fun DikcizHomeActivity.renderWalkthroughRestore(
    state: WalkthroughState,
) {
    lateinit var chosen: TextView
    lateinit var passwordInput: EditText
    lateinit var status: TextView
    var buttons: List<Button> = emptyList()
    fun setBusy(busy: Boolean, waiting: Boolean = false) {
        buttons.forEach { it.isEnabled = !busy }
        passwordInput.isEnabled = !busy
        status.text = when {
            !busy -> ""
            waiting -> getString(
                R.string
                    .dikciz_p4_walkthrough_restore_waiting,
            )
            else -> getString(
                R.string
                    .dikciz_p4_walkthrough_restore_working,
            )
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
            when (pending) {
                WalkthroughRestoreExit.Skip ->
                    walkthroughEvent(
                        state, WalkthroughEvent.Skip,
                    )
                WalkthroughRestoreExit.Cancel ->
                    walkthroughEvent(
                        state,
                        if (error == null) {
                            WalkthroughEvent.RestoreDone
                        } else {
                            WalkthroughEvent.RestoreCancelled
                        },
                    )
                null -> if (error == null) {
                    walkthroughEvent(
                        state, WalkthroughEvent.RestoreDone,
                    )
                } else {
                    DikcizMessages.show(this, R.string
                            .dikciz_p4_walkthrough_restore_failed, long = true)
                    walkthroughEvent(
                        state, WalkthroughEvent.RestoreFailed,
                    )
                }
            }
        }
    }
    fun requestExit(exit: WalkthroughRestoreExit) {
        // Leaving the screen forgets what was typed for the picker round trip.
        DikcizWalkthroughRestore.passphraseDraft = ""
        if (DikcizWalkthroughRestore.gate.requestExit(exit)) {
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
    buttons = walkthroughDialog(
        R.string.dikciz_p4_walkthrough_restore_title,
        getString(R.string.dikciz_restore_body),
        listOf(
            R.string.dikciz_restore_choose to {
                DikcizWalkthroughRestore.passphraseDraft = passwordInput.text.toString()
                chooseRestoreFile()
            },
            R.string.dikciz_p4_walkthrough_restore_pick to {
                val source = DikcizWalkthroughRestore.picked
                if (source == null) {
                    DikcizMessages.show(this, R.string.dikciz_restore_pick_first, long = true)
                } else {
                    startWalkthroughRestore(source, passwordInput.text.toString()) { started ->
                        if (started) setBusy(busy = true)
                    }
                    DikcizWalkthroughRestore.passphraseDraft = ""
                    passwordInput.text.clear()
                }
            },
            R.string.dikciz_dialog_cancel to {
                requestExit(WalkthroughRestoreExit.Cancel)
            },
            R.string.dikciz_p4_walkthrough_skip to {
                requestExit(WalkthroughRestoreExit.Skip)
            },
        ),
    ) { form ->
        chosen = TextView(this).apply {
            text = DikcizWalkthroughRestore.picked
                ?.let { getString(R.string.dikciz_restore_chosen, displayName(it)) }
                ?: getString(R.string.dikciz_restore_none)
            contentDescription = text
        }
        passwordInput = EditText(this).apply {
            hint = getString(R.string.dikciz_walkthrough_passphrase_hint)
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(DikcizWalkthroughRestore.passphraseDraft)
        }
        status = TextView(this)
        form.addView(chosen)
        form.addView(passwordInput)
        form.addView(status)
    }
    // Recreated mid-flight: stay busy until settle.
    if (DikcizWalkthroughRestore.gate.inFlight) {
        setBusy(busy = true)
    }
}

// detekt: UI boundary - any restore failure returns to Welcome with a toast, nothing written by this screen
@Suppress("TooGenericExceptionCaught")
private fun DikcizHomeActivity.startWalkthroughRestore(
    source: Uri,
    passphrase: String,
    onStarted: (Boolean) -> Unit,
) {
    if (!DikcizWalkthroughRestore.gate.tryStart()) {
        onStarted(false)
        return
    }
    onStarted(true)
    walkthroughWorker.execute {
        val error = try {
            val bytes = contentResolver.openInputStream(source)?.use { DikcizBackupCodec.readBounded(it) }
                ?: DikcizNativeCommands.failure("backup_unreadable", getString(R.string.dikciz_restore_unreadable))
            val preview = DikcizBackups.previewOwnerPick(applicationContext, bytes, passphrase.toCharArray())
            DikcizUiCommands.execute(
                "walkthrough:restore",
                DikcizBackups.TYPE_RESTORE,
                JSONObject()
                    .put("previewId", preview.getString("previewId"))
                    .put("sha256", preview.getString("sha256"))
                    .put("confirm", true)
                    .put("activateAutomation", false),
            )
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
        ) { _, _ ->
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
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    dialog.show()
}
