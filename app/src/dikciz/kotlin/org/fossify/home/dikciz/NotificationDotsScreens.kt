package org.fossify.home.dikciz

import android.content.ActivityNotFoundException
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import androidx.annotation.StringRes
import org.fossify.home.R
import org.fossify.home.dikciz.ui.UiButton
import org.fossify.home.dikciz.ui.UiButtonKind
import org.fossify.home.dikciz.ui.UiRow
import org.fossify.home.dikciz.ui.UiRowTrailing
import org.fossify.home.dikciz.ui.UiSize
import org.fossify.home.dikciz.ui.uiDp

internal const val NOTIFICATION_DOTS_ROW = "settings:item:notification-dots"
private const val SEMANTIC_DOTS_TURN_ON = "settings:notification-dots:turn-on"

private fun DikcizHomeActivity.hasDotAccess(): Boolean =
    DikcizAutomationStatus.hasNotificationListenerAccess(applicationContext)

@StringRes
private fun DikcizHomeActivity.notificationDotsSummary(on: Boolean): Int = when {
    !on -> R.string.dikciz_dots_summary_off
    hasDotAccess() -> R.string.dikciz_dots_summary_on
    else -> R.string.dikciz_dots_summary_no_access
}

/**
 * PL-9.1 settings row. Turning dots on asks first, so the switch moves only once the owner said yes. The line under
 * the title says when dots are on but Android's access is missing, and follows a return from Android's settings.
 */
internal fun DikcizHomeActivity.notificationDotsRow(
    row: SettingsRow,
    on: Boolean,
    save: (Boolean) -> Boolean,
    reopen: () -> Unit,
): View {
    val summary = notificationDotsSummary(on)
    lateinit var switchRow: UiRow
    switchRow = UiRow(this).configure(
        title = getString(row.title),
        subtitle = getString(summary),
        trailing = UiRowTrailing.Switch,
        switchChecked = on,
        onSwitchChanged = { enabled ->
            if (enabled) {
                switchRow.switchChecked = false
                confirmNotificationDots(save, reopen)
            } else if (save(false)) {
                reopen()
            } else {
                switchRow.switchChecked = true
                DikcizMessages.show(this, R.string.dikciz_settings_switch_failed)
            }
        },
    )
    val onFocus = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
        if (focused && summary != notificationDotsSummary(on)) reopen()
    }
    switchRow.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            view.viewTreeObserver.addOnWindowFocusChangeListener(onFocus)
        }

        override fun onViewDetachedFromWindow(view: View) {
            view.viewTreeObserver.removeOnWindowFocusChangeListener(onFocus)
        }
    })
    registerAutomationView(row.id, switchRow)
    return switchRow
}

/**
 * Says what Android's access lets an app do, what Frecency keeps of it and who else gets nothing, then turns dots on
 * and, when the access is missing, opens Android's screen for it.
 */
private fun DikcizHomeActivity.confirmNotificationDots(save: (Boolean) -> Boolean, reopen: () -> Unit) {
    val granted = hasDotAccess()
    var close: () -> Unit = {}
    val verb = getString(if (granted) R.string.dikciz_dots_on_verb else R.string.dikciz_dots_on_open_verb)
    val button = UiButton.create(this, verb, UiButtonKind.Filled) {
        val saved = save(true)
        close()
        if (saved) {
            reopen()
            if (!granted) openDotAccess()
        }
    }
    registerAutomationView(SEMANTIC_DOTS_TURN_ON, button)
    val holder = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val side = uiDp(UiSize.spacingDp[4])
        setPadding(side, uiDp(UiSize.spacingDp[2]), side, 0)
        addView(
            button,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }
    val dialog = DikcizDialogs.builder(this)
        .setTitle(R.string.dikciz_dots_on_title)
        .setMessage(R.string.dikciz_dots_on_body)
        .setView(holder)
        .setNegativeButton(R.string.dikciz_dialog_cancel, null)
        .create()
    close = dialog::dismiss
    showActiveDialog(
        dialog,
        settingsBack = SettingsBack.To(reopen),
        onDismiss = { automationViews.remove(SEMANTIC_DOTS_TURN_ON) },
    )
}

private fun DikcizHomeActivity.openDotAccess() {
    val settings = DikcizDeviceAccess.settingsIntent(this, DikcizDeviceAccessRequirement.NotificationListener)
    try {
        if (settings != null) {
            startActivity(settings)
            return
        }
        // detekt: device without notification-listener settings screen falls through to honest message below.
    } catch (ignored: ActivityNotFoundException) {
        // Said below, like a phone that has no such screen.
        // detekt: OEM security restriction on settings activity falls through to honest message below.
    } catch (ignored: SecurityException) {
        // Said below.
    }
    DikcizMessages.show(this, R.string.dikciz_device_access_request_unavailable, long = true)
}
