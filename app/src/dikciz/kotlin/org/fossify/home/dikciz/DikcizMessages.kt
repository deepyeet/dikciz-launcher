package org.fossify.home.dikciz

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import org.fossify.home.dikciz.ui.overlay.UiMessage
import org.fossify.home.dikciz.ui.overlay.UiOverlayHost

/**
 * PL-1.7b: every former toast site decided by the plan
 * table. Inside the Home window it is a kit message (one
 * at a time, TalkBack-read, Undo where possible). A toast
 * remains only where a message cannot be seen, named here:
 * outside Frecency's window (service, widget, receiver,
 * another activity without an overlay host), or while a
 * settings/grant dialog window is above the overlay
 * layer (settings pages move into a host in PL-7; grant
 * dialogs keep their window and real-touch check).
 */
internal object DikcizMessages {
    fun show(context: Context, text: CharSequence, long: Boolean = false) {
        val host = overlayHost(context)
        if (host == null || dialogWindowAbove(context)) {
            Toast.makeText(
                context,
                text,
                if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
            ).show()
            return
        }
        UiMessage.show(
            host,
            text,
            timeoutMs = if (long) {
                LONG_TIMEOUT_MS
            } else {
                UiOverlayHost.MESSAGE_TIMEOUT_MS
            },
        )
    }

    fun show(context: Context, textRes: Int, long: Boolean = false) {
        show(context, context.getString(textRes), long)
    }

    fun showUndo(
        context: Context,
        text: CharSequence,
        onUndo: () -> Unit,
    ) {
        val host = overlayHost(context)
        if (host == null || dialogWindowAbove(context)) {
            // No Undo affordance outside the window; the
            // text still says what happened (P-7).
            toast(context, text)
            return
        }
        UiMessage.showUndo(host, text, onUndo)
    }

    /** Message with one action; outside the window only the text shows. */
    fun showAction(
        context: Context,
        text: CharSequence,
        actionLabel: CharSequence,
        onAction: () -> Unit,
    ) {
        val host = overlayHost(context)
        if (host == null || dialogWindowAbove(context)) {
            toast(context, text)
            return
        }
        UiMessage.show(
            host,
            text,
            actionLabel = actionLabel,
            onAction = onAction,
            timeoutMs = LONG_TIMEOUT_MS,
        )
    }

    /** Message with two actions, e.g. Show and Undo. */
    fun showActions(
        context: Context,
        text: CharSequence,
        actionLabel: CharSequence,
        onAction: () -> Unit,
        secondActionLabel: CharSequence,
        onSecondAction: () -> Unit,
    ) {
        val host = overlayHost(context)
        if (host == null || dialogWindowAbove(context)) {
            toast(context, text)
            return
        }
        UiMessage.show(
            host,
            text,
            actionLabel = actionLabel,
            onAction = onAction,
            secondActionLabel = secondActionLabel,
            onSecondAction = onSecondAction,
            timeoutMs = LONG_TIMEOUT_MS,
        )
    }

    private fun toast(context: Context, text: CharSequence) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    private fun activityOf(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    private fun overlayHost(context: Context): UiOverlayHost? {
        val activity = activityOf(context) ?: return null
        if (activity.isFinishing || activity.isDestroyed) return null
        val root = activity.window?.decorView ?: return null
        return UiOverlayHost.findIn(root)
    }

    private fun dialogWindowAbove(context: Context): Boolean {
        // Any showing kit dialog window counts: settings
        // pages (activeDialog) and grant dialogs shown
        // directly (consent, activation) alike. Checking
        // only activeDialog left grant-dialog hints and
        // failures rendering unseen under the dialog.
        if (DikcizDialogs.anyDialogShowing) return true
        val activity = activityOf(context) as? DikcizHomeActivity
            ?: return false
        return activity.activeDialog?.isShowing == true
    }

    private const val LONG_TIMEOUT_MS = 6_000L
}
