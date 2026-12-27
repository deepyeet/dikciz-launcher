package org.fossify.home.dikciz

import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.uiDp

private const val SEMANTIC_POWER_TURN_ON = "settings:power-mode:turn-on"
private const val SEMANTIC_POWER_TURN_OFF = "settings:power-mode:turn-off"

/**
 * The sheet behind the Power mode switch (PL-8 8.2). Turning on says in three lines what becomes possible, and its
 * verb needs a real finger on the phone. Turning off lists what stops; it only tightens, so any activation will do.
 */
internal fun DikcizHomeActivity.confirmPowerMode(turnOn: Boolean, reopen: () -> Unit) {
    deregisterPolicySemanticViews()
    val semanticID = if (turnOn) SEMANTIC_POWER_TURN_ON else SEMANTIC_POWER_TURN_OFF
    val verb = getString(if (turnOn) R.string.dikciz_power_on_verb else R.string.dikciz_power_off_verb)
    var close: () -> Unit = {}
    val perform = {
        applyPowerMode(turnOn)
        close()
        reopen()
    }
    val verbButton: Button = if (turnOn) {
        styledPolicyButton(verb, semanticID, DikcizButtonRole.Primary, perform)
    } else {
        UiButton.create(this, verb, UiButtonKind.Delete) { perform() }.also {
            registerAutomationView(semanticID, it)
        }
    }
    val holder = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val side = uiDp(UiSize.spacingDp[4])
        setPadding(side, uiDp(UiSize.spacingDp[2]), side, 0)
        addView(
            verbButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(if (turnOn) R.string.dikciz_power_on_title else R.string.dikciz_power_off_title)
        .setMessage(if (turnOn) R.string.dikciz_power_on_body else R.string.dikciz_power_off_body)
        .setView(holder)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    close = dialog::dismiss
    showActiveDialog(
        dialog,
        policyDialog = turnOn,
        settingsBack = SettingsBack.To(reopen),
        onDismiss = { automationViews.remove(semanticID) },
    )
}

/** Applies the confirmed choice. Listeners and automation follow at once. */
internal fun DikcizHomeActivity.applyPowerMode(turnOn: Boolean) {
    if (turnOn) {
        DikcizPowerMode.turnOn(applicationContext)
        restartControlPlanes()
    } else {
        DikcizPowerMode.turnOff(applicationContext)
    }
    homeConfiguration?.let(::syncAutomationService)
}

/**
 * The question behind a shortcut tile that would open an access gate. Same rule as Power mode: opening needs a real
 * finger on the phone, whoever or whatever activated the tile. False when [toggle] opens nothing: nothing is asked.
 */
internal fun DikcizHomeActivity.askedBeforeGateOpens(
    controller: DikcizDockToggleController,
    toggle: DikcizDockToggle,
    open: () -> Unit,
): Boolean {
    if (!controller.opensGate(toggle)) return false
    deregisterPolicySemanticViews()
    var close: () -> Unit = {}
    val verbButton = styledPolicyButton(
        getString(R.string.dikciz_power_on_verb),
        "policy:toggle:${toggle.persistedValue}:turn-on",
        DikcizButtonRole.Primary,
    ) {
        close()
        // Still off: the confirmed tap can only open it.
        if (controller.opensGate(toggle)) open()
    }
    val holder = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val side = uiDp(UiSize.spacingDp[4])
        setPadding(side, uiDp(UiSize.spacingDp[2]), side, 0)
        addView(
            verbButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(getString(R.string.dikciz_toggle_on_title, toggle.label))
        .setMessage(R.string.dikciz_toggle_on_message)
        .setView(holder)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    close = dialog::dismiss
    showActiveDialog(dialog, policyDialog = true)
    return true
}
