package org.fossify.home.dikciz

import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.view.View
import java.util.concurrent.atomic.AtomicBoolean
import org.fossify.home.R
import org.fossify.home.dikciz.DikcizHomeActivity.Companion.BRIDGE_TERMUX_PERMISSION_REQUEST_CODE
import org.json.JSONArray
import org.json.JSONObject

internal const val SEMANTIC_SETTINGS_ROOT_ACCESS = "settings:item:root-access"
internal const val SEMANTIC_SETTINGS_TERMUX = "settings:item:termux"
internal const val SEMANTIC_ROOT_TOGGLE = "policy:root:toggle"
internal const val SEMANTIC_ROOT_CHECK = "policy:root:check"
internal const val SEMANTIC_ROOT_RETRY_OFF = "policy:root:retry-off"
internal const val SEMANTIC_ROOT_REAFFIRM_ALL = "policy:root:reaffirm"
internal const val SEMANTIC_ROOT_REAFFIRM_PREFIX = "policy:root:reaffirm:"
internal const val SEMANTIC_ROOT_RESET = "policy:root:reset"
internal const val SEMANTIC_TERMUX_TOGGLE = "policy:termux:toggle"
internal const val SEMANTIC_TERMUX_TEST = "policy:termux:test"
internal const val SEMANTIC_TERMUX_GRANT = "policy:termux:grant-permission"
internal const val SEMANTIC_TERMUX_APP_SETTINGS = "policy:termux:app-settings"
internal const val SEMANTIC_TERMUX_REAFFIRM_ALL = "policy:termux:reaffirm"
internal const val SEMANTIC_TERMUX_REAFFIRM_PREFIX = "policy:termux:reaffirm:"

private const val DISABLED_ALPHA = 0.5f
private const val TERMUX_TEST_TIMEOUT_MILLISECONDS = 15_000

/**
 * Pure presentation copy for the phone-only Root access and Termux setup
 * pages (D29-10, plan 4.7). Keeps plain-word state copy, the 4.7.5 limits,
 * and the three-step Termux checklist unit-testable without views.
 */
internal object DikcizRootUx {
    data class StatusCopy(
        val stateLabel: String,
        val detail: String,
    )

    data class TermuxStep(
        val title: String,
        val detail: String,
        val state: String,
    )

    fun phaseLabel(resources: Resources, phase: DikcizRootGate.Phase): String =
        resources.getString(
            when (phase) {
                DikcizRootGate.Phase.NeverOn -> R.string.dikciz_root_state_never_on
                DikcizRootGate.Phase.On -> R.string.dikciz_root_state_on
                DikcizRootGate.Phase.OffUnchecked -> R.string.dikciz_root_state_off_unchecked
                DikcizRootGate.Phase.Damaged -> R.string.dikciz_root_state_damaged
            },
        )

    fun statusCopy(resources: Resources, phase: DikcizRootGate.Phase): StatusCopy =
        StatusCopy(
            stateLabel = phaseLabel(resources, phase),
            detail = resources.getString(
                when (phase) {
                    DikcizRootGate.Phase.NeverOn -> R.string.dikciz_root_detail_never_on
                    DikcizRootGate.Phase.On -> R.string.dikciz_root_detail_on
                    DikcizRootGate.Phase.OffUnchecked -> R.string.dikciz_root_detail_off_unchecked
                    DikcizRootGate.Phase.Damaged -> R.string.dikciz_root_detail_damaged
                },
            ),
        )

    fun limitsNotes(resources: Resources): List<String> = listOf(
        resources.getString(R.string.dikciz_root_limit_shell),
        resources.getString(R.string.dikciz_root_limit_downgrade),
        resources.getString(R.string.dikciz_root_limit_cleared_data),
        resources.getString(R.string.dikciz_root_limit_older_grants),
        resources.getString(R.string.dikciz_root_limit_shell_uid),
    )

    fun termuxChecklist(
        resources: Resources,
        input: DikcizBridgeUx.Input,
    ): List<TermuxStep> {
        val step1State = when {
            input.corrupt -> resources.getString(R.string.dikciz_state_broken)
            input.termuxEnabled -> resources.getString(R.string.dikciz_state_on)
            else -> resources.getString(R.string.dikciz_state_off)
        }
        val step1Detail = when {
            input.corrupt -> resources.getString(R.string.dikciz_termux_step1_corrupt)
            input.termuxEnabled -> resources.getString(R.string.dikciz_termux_step1_on)
            else -> resources.getString(R.string.dikciz_termux_step1_off)
        }
        val apiMissing = input.termuxInstalled && !input.termuxRunCommandApiAvailable
        val apiDetail = input.termuxApiDetail.ifEmpty {
            DikcizBridges.classifyTermuxApi(
                installed = input.termuxInstalled,
                versionName = if (
                    input.termuxVariant == DikcizBridges.TERMUX_VARIANT_GOOGLE_PLAY
                ) {
                    "googleplay."
                } else {
                    null
                },
                permissionDefined = false,
                servicePresent = false,
            ).detail
        }
        val step2State = when {
            !input.termuxInstalled -> resources.getString(R.string.dikciz_termux_state_missing)
            apiMissing -> resources.getString(R.string.dikciz_state_cannot_run)
            input.termuxPermissionGranted -> resources.getString(R.string.dikciz_state_allowed)
            else -> resources.getString(R.string.dikciz_state_permission_missing)
        }
        val step2Detail = when {
            !input.termuxInstalled -> resources.getString(R.string.dikciz_termux_step2_not_installed)
            apiMissing -> apiDetail
            input.termuxPermissionGranted -> resources.getString(R.string.dikciz_termux_step2_granted)
            else -> resources.getString(R.string.dikciz_termux_permission_route)
        }
        return listOf(
            TermuxStep(
                title = resources.getString(R.string.dikciz_termux_step1_title),
                detail = step1Detail,
                state = step1State,
            ),
            TermuxStep(
                title = resources.getString(R.string.dikciz_termux_step2_title),
                detail = step2Detail,
                state = step2State,
            ),
            TermuxStep(
                title = resources.getString(R.string.dikciz_termux_step3_title),
                detail = resources.getString(R.string.dikciz_termux_step3_detail),
                state = resources.getString(R.string.dikciz_termux_step3_state),
            ),
        )
    }

    internal val probeInFlight = AtomicBoolean(false)

    /**
     * Set by the newest page showing "Checking", which may not be the page
     * that started the probe. Main thread only; cleared when the probe ends.
     */
    internal var probeListener: ((feedback: String?, error: String?) -> Unit)? = null

    @Volatile
    internal var returnToTermuxAfterPermission: Boolean = false
}

internal fun DikcizHomeActivity.rootAccessSummary(): String {
    DikcizRootGate.attach(applicationContext)
    return DikcizRootUx.phaseLabel(resources, DikcizRootGate.state().phase)
}

internal fun DikcizHomeActivity.termuxSummary(): String {
    DikcizBridges.attach(applicationContext)
    val state = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("termux-summary"),
        )
    }.getOrNull() ?: JSONObject()
    val input = bridgeUxInput(state, 0)
    return getString(DikcizBridgeUx.state(input, DikcizBridges.BRIDGE_TERMUX).label)
}

private fun View.setInteractiveEnabled(enabled: Boolean) {
    isEnabled = enabled
    alpha = if (enabled) 1f else DISABLED_ALPHA
}

// detekt: UI boundary - gate transitions catch persistence/runtime failures and surface them on the page
@Suppress("TooGenericExceptionCaught", "LongMethod")
internal fun DikcizHomeActivity.showRootAccessSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
    feedback: String? = null,
    actionError: String? = null,
) {
    DikcizRootGate.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = DikcizRootGate.state()
    val probing = DikcizRootUx.probeInFlight.get()
    val isDamaged = state.phase == DikcizRootGate.Phase.Damaged
    val copy = DikcizRootUx.statusCopy(resources, state.phase)
    val body = SettingsPageBody(this)

    fun rerender(
        nextFeedback: String? = null,
        nextError: String? = null,
    ) {
        showRootAccessSettings(
            settingsBack = SettingsBack.Keep,
            feedback = nextFeedback,
            actionError = nextError,
        )
    }

    fun actionFailed(error: Throwable): String = getString(
        R.string.dikciz_root_action_failed,
        DikcizUserErrors.message(resources, error, error.message.orEmpty()),
    )

    fun runProbeAsync(
        turningOn: Boolean,
        operation: () -> DikcizRootGate.State,
    ) {
        if (!DikcizRootUx.probeInFlight.compareAndSet(false, true)) return
        rerender()
        Thread(
            {
                val outcome = runCatching(operation)
                // Not the activity's handler: the flag must clear even if it is destroyed.
                Handler(Looper.getMainLooper()).post {
                    DikcizRootUx.probeInFlight.set(false)
                    val listener = DikcizRootUx.probeListener
                    DikcizRootUx.probeListener = null
                    outcome.fold(
                        onSuccess = { next ->
                            val message = when {
                                turningOn && next.phase == DikcizRootGate.Phase.On ->
                                    R.string.dikciz_root_result_on
                                turningOn && next.phase == DikcizRootGate.Phase.NeverOn ->
                                    R.string.dikciz_root_result_no_root
                                turningOn -> R.string.dikciz_root_result_unclear
                                next.phase == DikcizRootGate.Phase.NeverOn ->
                                    R.string.dikciz_root_result_no_root
                                next.phase == DikcizRootGate.Phase.On ->
                                    R.string.dikciz_root_result_check_still_on
                                else -> R.string.dikciz_root_result_check_still_allowed
                            }
                            listener?.invoke(getString(message), null)
                        },
                        onFailure = { listener?.invoke(null, actionFailed(it)) },
                    )
                }
            },
            "frecency-root-probe",
        ).apply {
            isDaemon = true
        }.start()
    }

    fun attemptTurnOff() {
        try {
            DikcizRootGate.turnOff(DikcizActor.ownerUi("root-access"))
            rerender(nextFeedback = getString(R.string.dikciz_root_after_off))
        } catch (error: Exception) {
            // A failed save is shown from the gate's own record below.
            rerender(
                nextError = actionFailed(error)
                    .takeIf { DikcizRootGate.unsavedChange == null },
            )
        }
    }

    val unsaved = DikcizRootGate.unsavedChange
    val errorMessage = when (unsaved) {
        DikcizRootGate.UnsavedChange.TurnOff ->
            getString(R.string.dikciz_root_turn_off_save_failed)
        DikcizRootGate.UnsavedChange.Reset ->
            getString(R.string.dikciz_root_reset_save_failed)
        null -> actionError
    }
    if (errorMessage != null) {
        val errorView = body.errorText(errorMessage)
        errorView.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        if (unsaved == DikcizRootGate.UnsavedChange.TurnOff) {
            val retryButton = body.armed(
                getString(R.string.dikciz_root_retry_turn_off),
                SEMANTIC_ROOT_RETRY_OFF,
                DikcizButtonRole.Destructive,
            ) { attemptTurnOff() }
            retryButton.setInteractiveEnabled(!probing)
        }
    }

    if (probing) {
        val progressView = body.text(getString(R.string.dikciz_root_probing))
        progressView.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    } else if (feedback != null) {
        val feedbackView = body.text(feedback)
        feedbackView.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    body.text(getString(R.string.dikciz_root_intro), muted = true)
    body.status(
        title = getString(R.string.dikciz_root_access_title),
        detail = copy.detail,
        state = copy.stateLabel,
    )

    body.armedSwitch(
        title = getString(R.string.dikciz_root_switch_title),
        subtitle = getString(R.string.dikciz_root_switch_subtitle),
        checked = state.phase == DikcizRootGate.Phase.On,
        enabled = !probing && !isDamaged,
        semanticID = SEMANTIC_ROOT_TOGGLE,
    ) {
        if (DikcizRootGate.state().phase == DikcizRootGate.Phase.On) {
            attemptTurnOff()
        } else {
            runProbeAsync(turningOn = true) {
                DikcizRootGate.turnOn(DikcizActor.ownerUi("root-access"))
            }
        }
    }

    val checkButton = body.armed(
        getString(R.string.dikciz_root_check),
        SEMANTIC_ROOT_CHECK,
    ) {
        runProbeAsync(turningOn = false) {
            DikcizRootGate.check(DikcizActor.ownerUi("root-access"))
        }
    }
    checkButton.setInteractiveEnabled(!probing && !isDamaged)

    val suspended = if (state.phase == DikcizRootGate.Phase.On) {
        DikcizRootGate.suspendedHolders(applicationContext)
    } else {
        emptyList()
    }
    if (suspended.isNotEmpty()) {
        body.heading(getString(R.string.dikciz_root_suspended_heading))
        body.text(getString(R.string.dikciz_root_suspended_intro), muted = true)
        fun reaffirm(ids: List<String>) {
            try {
                for (id in ids) {
                    DikcizRootGate.reaffirm(DikcizActor.ownerUi("root-access"), id)
                }
                rerender()
            } catch (error: Exception) {
                rerender(nextError = actionFailed(error))
            }
        }
        for (holder in suspended) {
            val button = body.armed(
                getString(R.string.dikciz_bridge_reaffirm, holder),
                SEMANTIC_ROOT_REAFFIRM_PREFIX + holder,
            ) { reaffirm(listOf(holder)) }
            button.setInteractiveEnabled(!probing)
        }
        val allButton = body.armed(
            getString(R.string.dikciz_root_reaffirm_all),
            SEMANTIC_ROOT_REAFFIRM_ALL,
        ) { reaffirm(suspended) }
        allButton.setInteractiveEnabled(!probing)
    }

    body.heading(getString(R.string.dikciz_root_limits_heading))
    for (note in DikcizRootUx.limitsNotes(resources)) {
        body.text(note, muted = true)
    }

    if (state.phase != DikcizRootGate.Phase.NeverOn) {
        body.dangerHeading(getString(R.string.dikciz_remove_heading))
        val resetButton = body.armed(
            getString(R.string.dikciz_root_reset),
            SEMANTIC_ROOT_RESET,
            DikcizButtonRole.Destructive,
        ) {
            // Cancel and Back also reopen this page; only a reset gets feedback.
            var resetDone = false
            confirmRemoval(
                title = getString(R.string.dikciz_root_reset_title),
                message = getString(R.string.dikciz_root_reset_message),
                verb = getString(R.string.dikciz_reset_verb),
                semanticID = SEMANTIC_ROOT_RESET,
                armed = true,
                reopen = {
                    val saved = resetDone && DikcizRootGate.unsavedChange == null
                    rerender(
                        nextFeedback = getString(R.string.dikciz_root_after_off)
                            .takeIf { saved },
                    )
                },
            ) {
                // A failed save is recorded by the gate and shown on reopen.
                runCatching { DikcizRootGate.reset(DikcizActor.ownerUi("root-access")) }
                resetDone = true
            }
        }
        resetButton.setInteractiveEnabled(!probing)
    }

    val page = settingsPage(getString(R.string.dikciz_root_access_title), body.view)
    showActiveDialog(
        page,
        policyDialog = true,
        settingsBack = settingsBack,
    )
    if (probing) {
        DikcizRootUx.probeListener = { nextFeedback, nextError ->
            if (!isFinishing && !isDestroyed && activeDialog === page) {
                rerender(nextFeedback, nextError)
            }
        }
    }
}

@Suppress("LongMethod")
internal fun DikcizHomeActivity.showTermuxSettings(
    settingsBack: SettingsBack = SettingsBack.Clear,
    testResult: String? = null,
) {
    DikcizBridges.attach(applicationContext)
    deregisterPolicySemanticViews()
    val state = runCatching {
        DikcizBridgeCommands.execute(
            applicationContext,
            DikcizBridges.TYPE_GET,
            JSONObject(),
            DikcizActor.ownerUi("termux"),
        )
    }.getOrNull() ?: JSONObject()
    val input = bridgeUxInput(state, 0)
    val row = DikcizBridgeUx.row(resources, input, DikcizBridges.BRIDGE_TERMUX)
    val section = state.optJSONObject(DikcizBridges.BRIDGE_TERMUX) ?: JSONObject()
    val enabled = section.optBoolean("enabled")
    val corrupt = state.optBoolean("corrupt")
    val body = SettingsPageBody(this)

    if (corrupt) body.errorText(getString(R.string.dikciz_bridges_corrupt))
    body.text(getString(R.string.dikciz_termux_page_intro), muted = true)
    body.status(
        title = getString(R.string.dikciz_termux_title),
        detail = row.whatChanged,
        state = getString(DikcizBridgeUx.state(input, DikcizBridges.BRIDGE_TERMUX).label),
    )

    body.heading(getString(R.string.dikciz_termux_checklist_heading))
    for (step in DikcizRootUx.termuxChecklist(resources, input)) {
        body.status(
            title = step.title,
            detail = step.detail,
            state = step.state,
        )
    }

    val sentence = testResult
        ?: if (enabled) DikcizBridgeUx.possibleNow(resources, input, DikcizBridges.BRIDGE_TERMUX) else null
    sentence?.let { text ->
        val view = body.text(text)
        view.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }

    body.armed(
        getString(
            if (enabled) R.string.dikciz_bridge_turn_off else R.string.dikciz_bridge_turn_on,
            row.title,
        ),
        SEMANTIC_TERMUX_TOGGLE,
    ) {
        bridgesUpdateFromUi(
            JSONObject().put(
                DikcizBridges.BRIDGE_TERMUX,
                JSONObject().put("enabled", !enabled),
            ),
        )
        showTermuxSettings(settingsBack = SettingsBack.Keep)
    }

    if (!input.termuxPermissionGranted && input.termuxRunCommandApiAvailable) {
        body.armed(
            getString(R.string.dikciz_grant_termux),
            SEMANTIC_TERMUX_GRANT,
        ) {
            DikcizRootUx.returnToTermuxAfterPermission = true
            requestBridgePermission(
                DikcizBridges.TERMUX_PERMISSION,
                BRIDGE_TERMUX_PERMISSION_REQUEST_CODE,
            )
        }
        body.armed(
            getString(R.string.dikciz_open_app_settings),
            SEMANTIC_TERMUX_APP_SETTINGS,
        ) {
            activeDialog?.dismiss()
            openAutomationAppSettings()
        }
    }

    body.armed(row.test.label, SEMANTIC_TERMUX_TEST) {
        val blocked = row.test.blockedReason
        if (blocked != null) {
            showTermuxSettings(
                settingsBack = SettingsBack.Keep,
                testResult = getString(R.string.dikciz_bridge_test_blocked, row.title, blocked),
            )
            return@armed
        }
        showTermuxSettings(
            settingsBack = SettingsBack.Keep,
            testResult = getString(R.string.dikciz_bridge_termux_running),
        )
        val shownPage = activeDialog
        Thread(
            {
                val result = runCatching {
                    DikcizBridgeCommands.execute(
                        applicationContext,
                        DikcizBridges.TYPE_TERMUX_RUN,
                        JSONObject()
                            .put("path", DikcizBridgeUx.TERMUX_ECHO_PATH)
                            .put("args", JSONArray().put(DikcizBridgeUx.TERMUX_ECHO_TEXT))
                            .put("background", true)
                            .put("waitForResult", true)
                            .put("timeoutMilliseconds", TERMUX_TEST_TIMEOUT_MILLISECONDS),
                        DikcizActor.ownerUi("termux"),
                    )
                }
                val text = DikcizBridgeUx.testResultText(
                    resources,
                    DikcizBridgeUx.TestAction.TermuxEcho,
                    result.getOrNull(),
                    result.exceptionOrNull()?.let {
                        DikcizUserErrors.message(resources, it, getString(R.string.dikciz_bridge_termux_failed))
                    },
                )
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    if (shownPage != null && activeDialog !== shownPage) return@post
                    showTermuxSettings(settingsBack = SettingsBack.Keep, testResult = text)
                }
            },
            "frecency-termux-test",
        ).apply {
            isDaemon = true
        }.start()
    }

    val suspended = section.optJSONArray("suspendedHolders")
    if (suspended != null && suspended.length() > 0) {
        val holders = (0 until suspended.length())
            .map { suspended.optString(it) }
            .filter { DikcizBridgeCommands.isHolderId(it) }
        if (holders.isNotEmpty()) {
            fun reaffirm(ids: List<String>) {
                bridgesUpdateFromUi(
                    JSONObject().put(
                        "reaffirmHolders",
                        JSONArray(ids.map { "${DikcizBridges.BRIDGE_TERMUX}:$it" }),
                    ),
                )
                showTermuxSettings(settingsBack = SettingsBack.Keep)
            }
            body.text(getString(R.string.dikciz_bridge_suspended))
            for (holder in holders) {
                body.armed(
                    getString(R.string.dikciz_bridge_reaffirm, holder),
                    SEMANTIC_TERMUX_REAFFIRM_PREFIX + holder,
                ) { reaffirm(listOf(holder)) }
            }
            body.armed(
                getString(R.string.dikciz_bridge_reaffirm_all, row.title),
                SEMANTIC_TERMUX_REAFFIRM_ALL,
            ) { reaffirm(holders) }
        }
    }

    body.heading(getString(R.string.dikciz_termux_build_heading))
    body.text(getString(R.string.dikciz_termux_build_note), muted = true)

    body.heading(getString(R.string.dikciz_termux_magisk_heading))
    body.text(getString(R.string.dikciz_termux_magisk_note), muted = true)

    body.text(getString(R.string.dikciz_bridge_where_line, row.whereAppears), muted = true)

    showActiveDialog(
        settingsPage(getString(R.string.dikciz_termux_title), body.view),
        policyDialog = true,
        settingsBack = settingsBack,
    )
}
