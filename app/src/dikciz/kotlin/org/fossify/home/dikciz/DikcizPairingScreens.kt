package org.fossify.home.dikciz

import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.Spinner
import kotlin.math.roundToInt
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButtonKind

/**
 * C2 pairing screen. A policy dialog like the rest of Remote
 * access, so its text and bounds are masked from agent
 * accessibility and screenshots. The code and name fields
 * carry no automation semantic ID, and Connect is a
 * real-finger-touch armed button: tap, longPress, setText,
 * accessibility clicks and injected gestures cannot start a
 * claim. The claim itself lives in memory in the auth class
 * for ten minutes; leaving this screen does not cancel it,
 * and reopening Connect a client shows the waiting or
 * connected state with Cancel / Disconnect.
 */
internal fun DikcizHomeActivity.showPairingSettings(
    replaceTokenId: String? = null,
    replaceName: String? = null,
    settingsBack: SettingsBack = SettingsBack.Keep,
    showExpired: Boolean = false,
) {
    val auth = remoteAccessAuth
    val body = SettingsPageBody(this)
    val handler = Handler(Looper.getMainLooper())
    var poll: Runnable? = null
    fun stopPolling() {
        poll?.let(handler::removeCallbacks)
        poll = null
    }
    fun reopen(expired: Boolean = false) {
        stopPolling()
        showPairingSettings(
            replaceTokenId, replaceName, SettingsBack.Keep,
            showExpired = expired,
        )
    }
    when (val state = auth.pairingState()) {
        is DikcizPairingState.Waiting -> {
            val minutes = ((state.claimExpiresAt -
                System.currentTimeMillis()) / 60_000L)
                .coerceAtLeast(1L)
            body.text(
                getString(
                    R.string.dikciz_pairing_waiting,
                    state.name, minutes,
                ),
            )
            body.text(
                getString(R.string.dikciz_pairing_disconnect_rule),
                muted = true,
            )
            body.button(
                getString(R.string.dikciz_pairing_cancel), null,
            ) {
                auth.cancelPairingClaim()
                reopen()
            }
            // Poll for the first login or claim expiry.
            poll = Runnable {
                val next = auth.pairingState()
                if (next !is DikcizPairingState.Waiting) {
                    reopen(
                        expired = next is DikcizPairingState.Idle,
                    )
                } else {
                    poll?.let { handler.postDelayed(it, 2_000L) }
                }
            }
            poll?.let { handler.postDelayed(it, 2_000L) }
        }
        is DikcizPairingState.Connected -> {
            body.text(
                if (state.sourceAddress == null) {
                    getString(
                        R.string.dikciz_pairing_connected,
                        state.name, state.idSuffix,
                    )
                } else {
                    getString(
                        R.string.dikciz_pairing_connected_from,
                        state.name, state.idSuffix, state.sourceAddress,
                    )
                },
            )
            body.text(
                getString(R.string.dikciz_pairing_disconnect_rule),
                muted = true,
            )
            body.armed(
                getString(R.string.dikciz_pairing_disconnect),
                "policy:pairing:disconnect",
                DikcizButtonRole.Destructive,
            ) {
                auth.disconnectPairing()
                restartControlPlanes()
                reopen()
            }
            body.button(
                getString(R.string.dikciz_pairing_done), null,
                UiButtonKind.Filled,
            ) {
                auth.dismissPairingConnected()
                showRemoteAccessAuthSettings(SettingsBack.Keep)
            }
        }
        DikcizPairingState.Idle -> {
            if (showExpired) {
                body.errorText(
                    getString(R.string.dikciz_pairing_expired),
                )
            }
            if (replaceName != null) {
                body.text(
                    getString(
                        R.string.dikciz_pairing_replace_intro,
                        replaceName,
                    ),
                    muted = true,
                )
            } else {
                body.text(
                    getString(R.string.dikciz_pairing_intro),
                    muted = true,
                )
            }
            val error = body.errorText("").apply {
                visibility = View.GONE
            }
            fun fail(message: String) {
                error.text = message
                error.contentDescription = message
                error.visibility = View.VISIBLE
            }
            val codeInput = body.field(
                getString(R.string.dikciz_pairing_code),
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            )
            codeInput.isSingleLine = true
            val nameInput = body.field(
                getString(R.string.dikciz_pairing_name),
                value = replaceName.orEmpty(),
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            )
            body.heading(
                getString(R.string.dikciz_pairing_choice_heading),
            )
            var choice = DikcizPairingChoice.LOOK_ONLY
            val durations = listOf(
                DikcizPairingChoice.DAY_MS,
                7L * DikcizPairingChoice.DAY_MS,
                30L * DikcizPairingChoice.DAY_MS,
                365L * DikcizPairingChoice.DAY_MS,
            )
            body.text(getString(R.string.dikciz_pairing_duration))
            val duration = Spinner(this).apply {
                contentDescription =
                    getString(R.string.dikciz_pairing_duration)
                minimumHeight =
                    (48 * resources.displayMetrics.density).roundToInt()
                adapter = ArrayAdapter(
                    this@showPairingSettings,
                    android.R.layout.simple_spinner_dropdown_item,
                    listOf(
                        R.string.dikciz_pairing_duration_day,
                        R.string.dikciz_pairing_duration_week,
                        R.string.dikciz_pairing_duration_month,
                        R.string.dikciz_pairing_duration_year,
                    ).map { getString(it) },
                )
                setSelection(2)
            }
            // Custom grants: the existing catalogue, minus the
            // grants pairing must never hand out. Hidden until
            // Custom is chosen; the auth class re-checks.
            val customChecks = DikcizRemotePolicy.GRANTS
                .filter { DikcizPairingChoice.grantAllowed(it.id) }
                .associate { grant ->
                    grant.id to CheckBox(this).apply {
                        text = grant.title + "\n" + grant.id + "\n" +
                            grant.description
                                .substringBefore(" Operation scope")
                        minHeight = (48 *
                            resources.displayMetrics.density).roundToInt()
                        visibility = View.GONE
                    }
                }
            val operateWarning = body.errorText(
                getString(R.string.dikciz_pairing_operate_warning),
            ).apply { visibility = View.GONE }
            val choices = listOf(
                Triple(
                    DikcizPairingChoice.LOOK_ONLY,
                    R.string.dikciz_pairing_look_only,
                    R.string.dikciz_pairing_look_only_detail,
                ),
                Triple(
                    DikcizPairingChoice.ORGANISE_HOME,
                    R.string.dikciz_pairing_organise,
                    R.string.dikciz_pairing_organise_detail,
                ),
                Triple(
                    DikcizPairingChoice.OPERATE_PHONE,
                    R.string.dikciz_pairing_operate,
                    R.string.dikciz_pairing_operate_detail,
                ),
                Triple(
                    DikcizPairingChoice.CUSTOM,
                    R.string.dikciz_pairing_custom,
                    R.string.dikciz_pairing_custom_detail,
                ),
            )
            val radios = choices.map { (value, title, detail) ->
                RadioButton(this).apply {
                    text = getString(title) + "\n" + getString(detail)
                    contentDescription = text
                    minHeight = (48 *
                        resources.displayMetrics.density).roundToInt()
                    isChecked = value == choice
                    setOnClickListener {
                        choice = value
                        duration.setSelection(
                            durations.indexOf(value.defaultDurationMs)
                                .coerceAtLeast(0),
                        )
                        operateWarning.visibility =
                            if (value ==
                                DikcizPairingChoice.OPERATE_PHONE
                            ) {
                                View.VISIBLE
                            } else {
                                View.GONE
                            }
                        customChecks.values.forEach { check ->
                            check.visibility =
                                if (value ==
                                    DikcizPairingChoice.CUSTOM
                                ) {
                                    View.VISIBLE
                                } else {
                                    View.GONE
                                }
                        }
                    }
                    body.add(this)
                }
            }
            radios.forEach { radio ->
                val original = radio.hasOnClickListeners()
                radio.setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        radios.filter { it !== radio }
                            .forEach { it.isChecked = false }
                    }
                }
                check(original || true)
            }
            customChecks.values.forEach { body.add(it) }
            body.add(duration)
            body.armed(
                getString(R.string.dikciz_pairing_connect),
                "policy:pairing:connect",
                DikcizButtonRole.Primary,
            ) {
                val grants = if (choice == DikcizPairingChoice.CUSTOM) {
                    customChecks.filterValues { it.isChecked }.keys
                } else {
                    choice.grants
                }
                try {
                    auth.beginPairingClaim(
                        codeInput.text.toString(),
                        nameInput.text.toString(),
                        grants,
                        durations[duration.selectedItemPosition],
                        replaceTokenId,
                    )
                    // A first record may have just been created;
                    // make sure listeners match it.
                    tsnetSupervisor.resetNonTransientBlock()
                    restartControlPlanes()
                    reopen()
                } catch (exception: DikcizRemoteAccessAuthException) {
                    if (exception.code ==
                        DikcizRemoteAccessAuth
                            .ERROR_PAIRING_CHECK_CODE
                    ) {
                        codeInput.error = getString(
                            R.string.dikciz_pairing_check_code,
                        )
                    }
                    fail(
                        exception.message ?: getString(
                            R.string.dikciz_pairing_check_code,
                        ),
                    )
                }
            }
        }
    }
    val page = settingsPage(
        getString(R.string.dikciz_pairing_title), body.view,
    )
    showActiveDialog(
        page,
        settingsBack = settingsBack,
        policyDialog = true,
        onShown = { clearRemoteAuthAutomationViews() },
        onDismiss = { stopPolling() },
    )
}
