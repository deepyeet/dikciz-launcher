package org.fossify.home.dikciz

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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
            .commit()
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

private fun DikcizHomeActivity.walkthroughEvent(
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
            Toast.makeText(
                this,
                R.string.dikciz_p4_walkthrough_starter_failed,
                Toast.LENGTH_LONG,
            ).show()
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

private fun DikcizHomeActivity.walkthroughDialog(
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

private fun DikcizHomeActivity.renderWalkthrough(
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
        WalkthroughState.Adopt -> walkthroughDialog(
            R.string.dikciz_p4_walkthrough_adopt_title,
            getString(R.string.dikciz_p4_walkthrough_adopt_body),
            listOf(
                R.string.dikciz_p4_walkthrough_adopt_check to {
                    if (homeConfigStore
                            .hasExistingConfiguration()
                    ) {
                        walkthroughEvent(
                            state,
                            WalkthroughEvent.AdoptGrantedValid,
                        )
                    } else {
                        Toast.makeText(
                            this,
                            R.string
                                .dikciz_p4_walkthrough_adopt_missing,
                            Toast.LENGTH_LONG,
                        ).show()
                        walkthroughEvent(
                            state,
                            WalkthroughEvent
                                .AdoptDeniedOrInvalid,
                        )
                    }
                },
                R.string.dikciz_p4_walkthrough_skip to {
                    walkthroughEvent(state, WalkthroughEvent.Skip)
                },
            ),
        )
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
    lateinit var pathInput: EditText
    lateinit var passwordInput: EditText
    lateinit var status: TextView
    var buttons: List<Button> = emptyList()
    fun setBusy(busy: Boolean, waiting: Boolean = false) {
        buttons.forEach { it.isEnabled = !busy }
        pathInput.isEnabled = !busy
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
                    Toast.makeText(
                        this,
                        R.string
                            .dikciz_p4_walkthrough_restore_failed,
                        Toast.LENGTH_LONG,
                    ).show()
                    walkthroughEvent(
                        state, WalkthroughEvent.RestoreFailed,
                    )
                }
            }
        }
    }
    fun requestExit(exit: WalkthroughRestoreExit) {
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
        getString(R.string.dikciz_p4_walkthrough_restore_body),
        listOf(
            R.string.dikciz_p4_walkthrough_restore_pick to {
                startWalkthroughRestore(
                    pathInput.text.toString(),
                    passwordInput.text.toString(),
                ) { started ->
                    if (started) setBusy(busy = true)
                }
                passwordInput.text.clear()
            },
            R.string.dikciz_dialog_cancel to {
                requestExit(WalkthroughRestoreExit.Cancel)
            },
            R.string.dikciz_p4_walkthrough_skip to {
                requestExit(WalkthroughRestoreExit.Skip)
            },
        ),
    ) { form ->
        pathInput = EditText(this).apply {
            hint = "Archive path"
            contentDescription = hint
            maxLines = 3
        }
        passwordInput = EditText(this).apply {
            hint = "Backup passphrase"
            contentDescription = hint
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        status = TextView(this)
        form.addView(pathInput)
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
    path: String,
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
            val preview = DikcizUiCommands.execute(
                "walkthrough:restore",
                DikcizBackups.TYPE_PREVIEW,
                JSONObject()
                    .put("path", path)
                    .put("passphrase", passphrase),
            )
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
