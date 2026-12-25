package org.fossify.home.dikciz

import android.app.Activity
import android.app.AlertDialog
import android.content.res.Resources
import android.os.SystemClock
import android.view.View
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * On-widget activation card for inactive HTML widgets.
 *
 * An inactive widget used to render dead text ("Inactive until
 * re-activated by the owner") with no button: the only
 * activation path was Settings > Diagnostics > Resources, which
 * the owner had to discover. The widget frame now shows a
 * native Activate / Not now card in place of the dead text.
 * Activate opens an owner-UI confirmation naming the unit and
 * what changed; confirming pins exactly that unit through the
 * same `resourceControl` target=activation owner-UI path as
 * the resources screen (ownerUi actor only, explicit unit
 * list), then the home re-renders. A data widget then runs,
 * its first projection read is refused for lack of consent,
 * and the consent card chain takes over — activation never
 * grants data consent by itself.
 *
 * Security shape mirrors the consent prompt: the card and the
 * dialog confirm arm only on a qualifying real owner touch
 * after the security-dialog arming delay, so semantic tap,
 * accessibility clicks, keyboard activation and injected
 * gestures cannot activate. The card is native UI, not widget
 * JavaScript (inactive widget code never runs); the unit key
 * and change summary come from the host's inactive-unit
 * details, and the widget title is shown quoted, bounded, as
 * a label only. "Not now" dismisses the card for the current
 * unit hash in this activity instance; a source change (new
 * hash) or a fresh activity asks again.
 */
internal object DikcizActivationPrompt {

    /** Host-bound facts about one inactive widget unit. */
    data class Request(
        val widgetId: String,
        val widgetTitle: String,
        /** "new" (never pinned) or "changed" (pin hash differs). */
        val change: String,
        val changedComponents: List<String>,
        val currentHash: String,
    ) {
        val unitKey: String get() = DikcizActivationPins.widgetKey(widgetId)

        /** Dismissal identity: a changed unit asks again. */
        val dismissalKey: String get() = "$unitKey@$currentHash"
    }

    /** Message rendered on the widget, above the buttons. */
    fun cardMessage(resources: Resources, request: Request): String =
        resources.getString(R.string.dikciz_activation_card, title(resources, request))

    fun dialogTitle(resources: Resources, request: Request): String =
        resources.getString(R.string.dikciz_activation_title, title(resources, request))

    private fun title(resources: Resources, request: Request): String =
        DikcizDataConsentPrompt.displayTitle(resources, request.widgetTitle)

    /**
     * Confirmation body: which exact unit, whether it was never
     * activated or changed since activation (with the changed
     * components), and that activation grants no data consent.
     */
    fun dialogMessage(resources: Resources, request: Request): String {
        val what = when {
            request.change == "new" ->
                resources.getString(R.string.dikciz_activation_new, request.unitKey)
            request.changedComponents.isEmpty() ->
                resources.getString(R.string.dikciz_activation_changed, request.unitKey)
            else -> resources.getString(
                R.string.dikciz_activation_changed_parts,
                request.unitKey,
                request.changedComponents.joinToString(", "),
            )
        }
        return what + resources.getString(R.string.dikciz_activation_terms)
    }

    /**
     * The `resourceControl` activation request for one unit.
     * Carries the reviewed hash as `expectedHashes` so a unit
     * changed between the confirmation dialog and the pin
     * write is refused instead of pinned unreviewed.
     */
    fun activationRequest(request: Request): JSONObject =
        JSONObject()
            .put("target", "activation")
            .put("units", JSONArray(listOf(request.unitKey)))
            .put(
                "expectedHashes",
                JSONObject().put(request.unitKey, request.currentHash),
            )

    /**
     * Pin the unit through the phone-only owner-UI path,
     * identical to the resources screen: same TYPE_CONTROL
     * handler, same mayActivate owner check. Throws on refusal.
     * Call off the main thread.
     */
    fun activate(request: Request) {
        DikcizUiCommands.execute(
            "home:widget-activation",
            DikcizOperations.TYPE_CONTROL,
            activationRequest(request),
        )
    }

    /**
     * Native Activate / Not now card filling the widget frame.
     * Long-press forwards to the widget's own long-press (edit
     * actions) so the card never traps the widget.
     */
    fun createCard(
        activity: Activity,
        request: Request,
        shownAtUptimeMilliseconds: Long,
        onActivate: () -> Unit,
        onDismiss: () -> Unit,
        onLongClick: () -> Unit,
    ): View = DikcizDataConsentPrompt.createPromptCard(
        context = activity,
        message = cardMessage(activity.resources, request),
        primaryText = activity.getString(R.string.dikciz_activate),
        primaryDescription = activity.getString(
            R.string.dikciz_activate_named, title(activity.resources, request),
        ),
        shownAtUptimeMilliseconds = shownAtUptimeMilliseconds,
        onPrimary = onActivate,
        onDismiss = onDismiss,
        onLongClick = onLongClick,
    )

    /**
     * Owner-UI confirmation dialog. Confirm runs [activate] on
     * [worker] (the pin write and configuration load are disk
     * work), then [onActivated] on the main thread via
     * [postToMain]; the caller re-renders the home, which
     * starts the widget and lets the consent card chain prompt
     * for any data it reads. Cancel leaves the card in place.
     */
    fun showConfirmation(
        activity: Activity,
        request: Request,
        worker: (Runnable) -> Unit,
        postToMain: (Runnable) -> Unit,
        onActivated: () -> Unit,
    ): AlertDialog {
        // PL-1.7a grant dialog: kit styling only; the
        // real-touch arming below is unchanged and does
        // not depend on a separate window (view-level
        // MotionEvent check). Second-reviewer flag.
        val dialog = DikcizDialogs.builder(activity)
            .setTitle(dialogTitle(activity.resources, request))
            .setMessage(dialogMessage(activity.resources, request))
            .setPositiveButton(R.string.dikciz_activate, null)
            .setNegativeButton(R.string.dikciz_keep_inactive, null)
            .create()
        dialog.show()
        val shownAt = SystemClock.uptimeMillis()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.let { button ->
            with(DikcizDataConsentPrompt) {
                button.armRealOwnerTouch(shownAt, activity.getString(R.string.dikciz_activate)) {
                    worker(
                        Runnable {
                            runCatching { activate(request) }
                                .onSuccess {
                                    postToMain(
                                        Runnable {
                                            dialog.dismiss()
                                            onActivated()
                                        },
                                    )
                                }
                                .onFailure { exception ->
                                    postToMain(
                                        Runnable {
                                            DikcizMessages.show(
                                                activity,
                                                exception.message ?: activity.getString(
                                                    R.string.dikciz_activation_failed,
                                                ),
                                                long = true,
                                            )
                                        },
                                    )
                                }
                        },
                    )
                }
            }
        }
        return dialog
    }
}
