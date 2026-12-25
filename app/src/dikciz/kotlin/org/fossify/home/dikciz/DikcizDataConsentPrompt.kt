package org.fossify.home.dikciz

import kotlin.math.roundToInt
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.fossify.home.R
import org.json.JSONObject

/**
 * On-widget consent prompt for data projections.
 *
 * A placed HTML widget that reads a projection without a current
 * per-widget consent used to render only a cryptic hint telling
 * the owner to hunt through Settings > Automation > Data
 * surface, pick the widget address and type the projection kind
 * by hand. The widget host now observes the bridge reply: a
 * `data_projection_no_consent` failure raises a native overlay
 * on the widget itself naming the data in plain words, with an
 * Allow button. Allow opens an owner-UI confirmation dialog
 * with the kind prefilled from the failed request and the
 * widget address bound automatically; confirming writes the
 * consent through the exact same phone-only `dataSurfaceUpdate`
 * owner-UI path as the settings form (the handler captures the
 * current source hash server-side and refuses every non-owner-UI
 * actor), then the widget reloads.
 *
 * Security shape is unchanged:
 * - Consent stays keyed by (widgetAddress, kind, sourceHash,
 *   fieldsVersion); editing the widget source, copying or
 *   moving it still suspends consent until re-approved.
 * - No MCP/remote consent path exists. The overlay and the
 *   dialog confirm button arm only on a qualifying real owner
 *   touch after the security-dialog arming delay (the same
 *   mechanism as the policy dialog buttons), so semantic tap,
 *   accessibility clicks, keyboard activation and injected
 *   gestures cannot consent.
 * - The prompt is native UI, not widget JavaScript: a widget
 *   cannot draw, move or dismiss it, and the kind/address in
 *   the dialog come from the host, never from widget-supplied
 *   text. The widget title is the only widget-influenced string
 *   and it is shown quoted, as a label only.
 * - Custom apps never get the prompt; they hold no consent.
 */
internal object DikcizDataConsentPrompt {

    /** One consent the owner is being asked for. */
    data class Request(
        val kind: String,
        val widgetAddress: String,
        val widgetTitle: String,
    )

    /**
     * The projection kind a bridge request was refused for lack
     * of consent, or null when the reply is anything else. The
     * kind must be a real projection kind; a widget cannot get
     * a prompt for a kind the data surface does not serve.
     */
    fun noConsentKind(
        request: JSONObject,
        response: JSONObject,
    ): String? {
        if (request.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            DikcizDataSurface.TYPE_PROJECTION
        ) {
            return null
        }
        if (response.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            DikcizAutomationControlPlane.TYPE_ERROR ||
            response.optString(DikcizAutomationControlPlane.KEY_CODE) !=
            DikcizDataSurface.ERROR_NO_CONSENT
        ) {
            return null
        }
        return request.optString(KEY_KIND)
            .takeIf { it in DikcizDataSurface.PROJECTION_KINDS }
    }

    /**
     * The projection kind a bridge request successfully read, or
     * null. A success clears any prompt for that kind (consent
     * may have been granted in settings while it was showing).
     */
    fun successKind(
        request: JSONObject,
        response: JSONObject,
    ): String? {
        if (request.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            DikcizDataSurface.TYPE_PROJECTION
        ) {
            return null
        }
        if (response.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            DikcizAutomationControlPlane.TYPE_RESULT) return null
        // An unavailable result is not a success: it raises the
        // next-step card instead of clearing prompts.
        val result = response.optJSONObject(KEY_RESULT)
        if (result?.optString(KEY_STATE) == STATE_UNAVAILABLE) {
            return null
        }
        return request.optString(KEY_KIND)
            .takeIf { it in DikcizDataSurface.PROJECTION_KINDS }
    }

    /** Settings surface a next-step card deep-links to. */
    enum class NextStepTarget { DataSurface, Privileged }

    /** One blocked-but-consented read the owner can unblock. */
    data class NextStep(
        val kind: String,
        val reason: String,
        val target: NextStepTarget,
    ) {
        val key: String get() = "$kind:$reason"
    }

    /**
     * The next step for a consented read that returned
     * `state:"unavailable"` for an owner-fixable reason
     * (enrolment, Android permission, notification gate or
     * listener), or null for anything else. The reason set is
     * closed: a widget cannot fabricate a card, and reasons
     * with no settings fix (offline weather, suspended grant)
     * render in-widget only.
     */
    fun unavailableNextStep(
        request: JSONObject,
        response: JSONObject,
    ): NextStep? {
        if (request.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            DikcizDataSurface.TYPE_PROJECTION
        ) {
            return null
        }
        if (response.optString(DikcizAutomationControlPlane.KEY_TYPE) !=
            DikcizAutomationControlPlane.TYPE_RESULT) return null
        val result = response.optJSONObject(KEY_RESULT) ?: return null
        if (result.optString(KEY_STATE) != STATE_UNAVAILABLE) {
            return null
        }
        val kind = request.optString(KEY_KIND)
            .takeIf { it in DikcizDataSurface.PROJECTION_KINDS }
            ?: return null
        val reason = result.optString(KEY_REASON)
        val target = when (reason) {
            "enrolment_required", "permission_required" ->
                NextStepTarget.DataSurface
            "notification_gate_disabled",
            "notification_listener_unavailable" ->
                NextStepTarget.Privileged
            else -> return null
        }
        return NextStep(kind, reason, target)
    }

    /**
     * What the next-step card's button does. Calendar/contacts
     * blocks are fixed in place (0.56.0): enrol and/or show the
     * Android permission prompt directly from the widget, or —
     * when Android has permanently denied the permission and
     * would silently no-op a request — deep-link to Frecency's
     * Android app settings with that state stated plainly.
     * Everything else still deep-links its settings surface.
     */
    enum class NextStepAction {
        GrantPermission,
        TurnOnDomain,
        OpenAppSettings,
        OpenDataSurface,
        OpenPrivileged,
    }

    fun nextStepAction(
        step: NextStep,
        grantState: DikcizPermissionUx.GrantState?,
    ): NextStepAction {
        val domain = DikcizPermissionUx.forKind(step.kind)
        if (domain != null && grantState != null) {
            when (step.reason) {
                "permission_required" -> return when (grantState) {
                    DikcizPermissionUx.GrantState
                        .PermanentlyDenied ->
                        NextStepAction.OpenAppSettings
                    else -> NextStepAction.GrantPermission
                }
                "enrolment_required" -> return when (grantState) {
                    DikcizPermissionUx.GrantState
                        .PermanentlyDenied ->
                        NextStepAction.OpenAppSettings
                    else -> NextStepAction.TurnOnDomain
                }
            }
        }
        return when (step.target) {
            NextStepTarget.DataSurface ->
                NextStepAction.OpenDataSurface
            NextStepTarget.Privileged ->
                NextStepAction.OpenPrivileged
        }
    }

    /**
     * Whether a pending next step is now unblocked by an
     * Android permission grant, so the widget must reload and
     * re-read its projection. Granting the permission (or
     * enrolling while it was already granted) does not by
     * itself re-run the widget's read: rebuilding the card on
     * focus return alone left the stale unavailable result
     * under a fresh asking card. Only calendar/contacts
     * domain steps blocked on enrolment/permission reload,
     * and only once the domain is enrolled for reads AND the
     * grant state is actually Granted: Granted alone does not
     * unblock an enrolment_required step (the re-read would
     * still return unavailable, after the pending step had
     * already been cleared). Askable/PermanentlyDenied and
     * not-enrolled keep the card, and non-domain steps
     * (notifications) are unaffected by this grant.
     */
    fun shouldReloadOnGrant(
        step: NextStep?,
        grantState: DikcizPermissionUx.GrantState?,
        enrolled: Boolean,
    ): Boolean {
        if (step == null || !enrolled ||
            grantState != DikcizPermissionUx.GrantState.Granted
        ) {
            return false
        }
        if (DikcizPermissionUx.forKind(step.kind) == null) {
            return false
        }
        return step.reason == "permission_required" ||
            step.reason == "enrolment_required"
    }

    /** Plain-words next-step card message for one blocked read. */
    fun nextStepMessage(resources: Resources, step: NextStep): String =
        nextStepMessage(resources, step, null)

    fun nextStepMessage(
        resources: Resources,
        step: NextStep,
        grantState: DikcizPermissionUx.GrantState?,
    ): String {
        val domain = DikcizPermissionUx.forKind(step.kind)
        if (domain != null &&
            grantState ==
            DikcizPermissionUx.GrantState.PermanentlyDenied &&
            step.reason in setOf(
                "permission_required", "enrolment_required",
            )
        ) {
            return DikcizPermissionUx.statusLine(
                resources,
                domain,
                enrolled = step.reason == "permission_required",
                state = grantState,
            )
        }
        return resources.getString(
            when (step.reason) {
                "enrolment_required" -> when (step.kind) {
                    "agenda" -> R.string.dikciz_next_calendar_off
                    "contacts" -> R.string.dikciz_next_contacts_off
                    else -> R.string.dikciz_next_data_off
                }
                "permission_required" -> when (step.kind) {
                    "agenda" -> R.string.dikciz_next_calendar_permission
                    "contacts" -> R.string.dikciz_next_contacts_permission
                    else -> R.string.dikciz_next_permission
                }
                "notification_gate_disabled" -> R.string.dikciz_next_notification_gate
                "notification_listener_unavailable" ->
                    R.string.dikciz_next_notification_listener
                else -> R.string.dikciz_next_settings
            },
        )
    }

    fun nextStepButtonText(resources: Resources, step: NextStep): String =
        nextStepButtonText(resources, step, null)

    fun nextStepButtonText(
        resources: Resources,
        step: NextStep,
        grantState: DikcizPermissionUx.GrantState?,
    ): String {
        val domain = DikcizPermissionUx.forKind(step.kind)
        val name = domain?.let { resources.getString(it.plainName) }
        return when (nextStepAction(step, grantState)) {
            NextStepAction.GrantPermission -> resources.getString(
                R.string.dikciz_next_grant,
                name ?: resources.getString(R.string.dikciz_next_android),
            )
            NextStepAction.TurnOnDomain -> resources.getString(
                R.string.dikciz_next_turn_on,
                name ?: resources.getString(R.string.dikciz_next_this_data),
            )
            NextStepAction.OpenAppSettings ->
                resources.getString(R.string.dikciz_perm_open_android_settings)
            NextStepAction.OpenDataSurface ->
                resources.getString(R.string.dikciz_next_open_data_surface)
            NextStepAction.OpenPrivileged ->
                resources.getString(R.string.dikciz_next_open_privileged)
        }
    }

    /** Plain-words name of the data one projection kind reads. */
    fun dataDescription(resources: Resources, kind: String): String = resources.getString(
        when (kind) {
            "agenda" -> R.string.dikciz_data_agenda
            "contacts" -> R.string.dikciz_data_contacts
            "frecency" -> R.string.dikciz_data_frecency
            "notifications" -> R.string.dikciz_data_notifications
            "device" -> R.string.dikciz_data_device
            "clock" -> R.string.dikciz_data_clock
            "weather" -> R.string.dikciz_data_weather
            else -> R.string.dikciz_data_other
        },
    )

    /**
     * The widget title is the only widget-influenced string in
     * the prompt, so bound it before display: collapse every
     * run of whitespace, control and format characters (which
     * could fake line breaks or reorder the quoted label) to a
     * single space, then cap the result so a long title cannot
     * push the data description or the buttons off the card.
     */
    internal fun displayTitle(resources: Resources, widgetTitle: String): String {
        val collapsed = widgetTitle
            .map { char ->
                if (char.isWhitespace() || char.isISOControl() ||
                    Character.getType(char) ==
                    Character.FORMAT.toInt()
                ) {
                    ' '
                } else {
                    char
                }
            }
            .joinToString("")
            .replace(Regex(" +"), " ")
            .trim()
            .ifEmpty { return resources.getString(R.string.dikciz_consent_this_widget) }
        if (collapsed.length <= MAX_DISPLAY_TITLE_CHARS) {
            return collapsed
        }
        var head = collapsed.take(MAX_DISPLAY_TITLE_CHARS - 1)
        if (head.last().isHighSurrogate()) {
            head = head.dropLast(1)
        }
        return head.trimEnd() + "…"
    }

    /** Message rendered on the widget, above the Allow button. */
    fun overlayMessage(resources: Resources, widgetTitle: String, kind: String): String =
        resources.getString(
            R.string.dikciz_consent_overlay_message,
            displayTitle(resources, widgetTitle),
            dataDescription(resources, kind),
        )

    fun dialogTitle(resources: Resources, kind: String): String = resources.getString(
        R.string.dikciz_consent_dialog_title, dataDescription(resources, kind),
    )

    /**
     * Confirmation body: what is consented, for which exact
     * widget, and what suspends it again. Agenda/contacts also
     * need domain enrolment plus the Android permission, which
     * consent alone does not grant; say so before the tap, not
     * after the reload still shows nothing.
     */
    fun dialogMessage(resources: Resources, request: Request): String {
        val message = resources.getString(
            R.string.dikciz_consent_dialog_message,
            displayTitle(resources, request.widgetTitle),
            request.widgetAddress,
            dataDescription(resources, request.kind),
        )
        return message + when (request.kind) {
            "agenda" -> resources.getString(R.string.dikciz_consent_dialog_agenda)
            "contacts" -> resources.getString(R.string.dikciz_consent_dialog_contacts)
            else -> ""
        }
    }

    /**
     * The `dataSurfaceUpdate` patch for one consent. Address and
     * kind only: the handler captures the source hash from the
     * current widget on the phone, never from the caller.
     */
    fun consentPatch(request: Request): JSONObject =
        DikcizDataSurfaceUiPatch.consentPatch(
            request.widgetAddress,
            request.kind,
            enabled = true,
        )

    /**
     * Write the consent through the phone-only owner-UI path,
     * identical to the Data surface settings form: same
     * `dataSurfaceUpdate` handler, same owner check (enrolment
     * field class, owner-UI actor only). Throws on refusal.
     */
    fun consent(context: Context, request: Request) {
        DikcizDataSurfaceCommands.execute(
            context.applicationContext,
            DikcizDataSurface.TYPE_UPDATE,
            JSONObject().put("patch", consentPatch(request)),
            DikcizActor.ownerUi("dataSurface"),
        )
    }

    /**
     * Prompt bookkeeping for one placed widget view. Kinds queue
     * in first-failure order (a widget may read several
     * projections); "Not now" dismisses a kind for the life of
     * this view instance so the widget's periodic refresh does
     * not nag, and a later reload or re-add asks again. Pure
     * and unit-tested; the view renders [current].
     */
    internal class State {
        private val pending = LinkedHashSet<String>()
        private val dismissed = mutableSetOf<String>()
        private val pendingNextSteps = LinkedHashMap<String, NextStep>()
        private val dismissedNextSteps = mutableSetOf<String>()

        /** Record a no-consent failure; true if the UI changes. */
        fun onNoConsent(kind: String): Boolean {
            if (kind in dismissed) return false
            return pending.add(kind)
        }

        /** Consent granted or a read succeeded: stop prompting. */
        fun onResolved(kind: String): Boolean {
            dismissed.remove(kind)
            dismissedNextSteps.removeAll { it.startsWith("$kind:") }
            val nextStepRemoved =
                pendingNextSteps.keys.removeAll {
                    it.startsWith("$kind:")
                }
            return pending.remove(kind) || nextStepRemoved
        }

        /**
         * Record a blocked read; true if the UI should
         * re-render. A repeat of an already-pending step also
         * re-renders: the permission grant state behind it may
         * have changed (asked -> permanently denied), and the
         * view's overlay-key check suppresses the re-render
         * when nothing actually changed.
         */
        fun onUnavailable(step: NextStep): Boolean {
            if (step.key in dismissedNextSteps) return false
            pendingNextSteps[step.key] = step
            return true
        }

        /** Owner said "Not now" for this next step in this view. */
        fun onNextStepDismiss(step: NextStep): Boolean {
            dismissedNextSteps.add(step.key)
            return pendingNextSteps.remove(step.key) != null
        }

        /** The next step the overlay should show, if any. */
        fun currentNextStep(): NextStep? =
            pendingNextSteps.values.firstOrNull()

        /** Snapshot of every pending next step, in queue order. */
        fun pendingNextStepsSnapshot(): List<NextStep> =
            pendingNextSteps.values.toList()

        /** Owner said "Not now" for this kind in this view. */
        fun onDismiss(kind: String): Boolean {
            dismissed.add(kind)
            return pending.remove(kind)
        }

        /** The kind the overlay should show, if any. */
        fun current(): String? = pending.firstOrNull()

        fun isEmpty(): Boolean = pending.isEmpty()
    }

    /**
     * Native overlay card for the bottom of the widget: plain
     * message, Allow (primary) and Not now. Allow arms only on
     * a real owner touch that began at least the security-dialog
     * delay after [shownAtUptimeMilliseconds], so a tap already
     * in flight when the card appears cannot land on it and no
     * injected/semantic click can consent. Long-press forwards
     * to the widget's own long-press (edit actions) so the card
     * never traps the widget.
     */
    fun createOverlay(
        context: Context,
        request: Request,
        shownAtUptimeMilliseconds: Long,
        onAllow: () -> Unit,
        onDismiss: () -> Unit,
        onLongClick: () -> Unit,
    ): View = createPromptCard(
        context = context,
        message = overlayMessage(context.resources, request.widgetTitle, request.kind),
        primaryText = context.getString(R.string.dikciz_consent_allow),
        primaryDescription = context.getString(
            R.string.dikciz_consent_allow_description,
            dataDescription(context.resources, request.kind),
        ),
        shownAtUptimeMilliseconds = shownAtUptimeMilliseconds,
        onPrimary = onAllow,
        onDismiss = onDismiss,
        onLongClick = onLongClick,
    )

    /**
     * Shared native prompt card: plain message, one armed
     * primary button and Not now. Used by the consent overlay
     * and the activation card so both keep identical real-touch
     * arming and long-press forwarding.
     */
    internal fun createPromptCard(
        context: Context,
        message: String,
        primaryText: String,
        primaryDescription: String,
        shownAtUptimeMilliseconds: Long,
        onPrimary: () -> Unit,
        onDismiss: () -> Unit,
        onLongClick: () -> Unit,
    ): View {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).roundToInt()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(OVERLAY_BACKGROUND)
                setStroke(dp(1), OVERLAY_BORDER)
            }
            elevation = dp(6).toFloat()
            isLongClickable = true
            setOnLongClickListener {
                onLongClick()
                true
            }
        }
        card.addView(
            TextView(context).apply {
                text = message
                contentDescription = text
                setTextColor(Color.WHITE)
                textSize = 14f
            },
        )
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        row.addView(
            Button(context).apply {
                text = context.getString(R.string.dikciz_prompt_not_now)
                contentDescription = text
                minHeight = dp(48)
                setOnClickListener { onDismiss() }
            },
        )
        row.addView(
            Button(context).apply {
                text = primaryText
                contentDescription = primaryDescription
                minHeight = dp(48)
                armRealOwnerTouch(shownAtUptimeMilliseconds, primaryText) {
                    onPrimary()
                }
            },
        )
        card.addView(row)
        return card
    }

    /**
     * Owner-UI confirmation dialog. One real tap on Allow
     * consents (kind and address prefilled/bound by the host);
     * Cancel leaves the on-widget prompt in place. The confirm
     * button uses the same real-touch arming as the policy
     * dialog, measured from when the dialog was shown.
     */
    fun showConfirmation(
        activity: Activity,
        request: Request,
        onConsented: () -> Unit,
    ): AlertDialog {
        // PL-1.7a grant dialog: kit styling only; the
        // real-touch arming below is unchanged and does
        // not depend on a separate window (view-level
        // MotionEvent check). Second-reviewer flag.
        val dialog = DikcizDialogs.builder(activity)
            .setTitle(dialogTitle(activity.resources, request.kind))
            .setMessage(dialogMessage(activity.resources, request))
            .setPositiveButton(R.string.dikciz_consent_allow, null)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        dialog.show()
        val shownAt = SystemClock.uptimeMillis()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            ?.armRealOwnerTouch(shownAt) {
                runCatching { consent(activity, request) }
                    .onSuccess {
                        dialog.dismiss()
                        onConsented()
                    }
                    .onFailure { exception ->
                        DikcizMessages.show(activity, exception.message
                                ?: "Consent could not be saved", long = true)
                    }
            }
        return dialog
    }

    /**
     * Run [action] only for a click that was armed by a
     * qualifying real owner touch (finger/stylus on a physical
     * touchscreen, inside the button, begun after the arming
     * delay) and completed promptly. Mirrors the policy dialog
     * button in DikcizHomeActivity; an unarmed click is ignored
     * with a hint instead of failing silently.
     */
    internal fun Button.armRealOwnerTouch(
        shownAtUptimeMilliseconds: Long,
        label: String = "Allow",
        action: () -> Unit,
    ) {
        var armedDownTime = -1L
        setOnTouchListener { view, event ->
            val pointer = event.actionIndex
            val qualifies = DikcizAgentCards.isRealOwnerTouch(
                action = event.actionMasked,
                toolType = event.getToolType(pointer),
                deviceId = event.deviceId,
                source = event.source,
                downTime = event.downTime,
                eventTime = event.eventTime,
                x = event.getX(pointer),
                y = event.getY(pointer),
                width = view.width,
                height = view.height,
            )
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    armedDownTime = if (
                        qualifies &&
                        DikcizBridges.securityDialogArmed(
                            shownAtUptimeMilliseconds,
                            event.downTime,
                        )
                    ) {
                        event.downTime
                    } else {
                        -1L
                    }
                MotionEvent.ACTION_UP -> {
                    if (!qualifies ||
                        armedDownTime != event.downTime
                    ) {
                        armedDownTime = -1L
                    }
                }
                MotionEvent.ACTION_CANCEL -> armedDownTime = -1L
            }
            false
        }
        setOnClickListener {
            val armed = armedDownTime
            armedDownTime = -1L
            if (armed < 0L ||
                SystemClock.uptimeMillis() - armed > ARM_WINDOW_MS
            ) {
                DikcizMessages.show(context, "Tap $label again to confirm")
                return@setOnClickListener
            }
            action()
        }
    }

    private const val MAX_DISPLAY_TITLE_CHARS = 70
    private const val KEY_KIND = "kind"
    private const val KEY_RESULT = "result"
    private const val KEY_STATE = "state"
    private const val KEY_REASON = "reason"
    private const val STATE_UNAVAILABLE = "unavailable"
    private const val ARM_WINDOW_MS = 10_000L
    // Literal ARGB (Color.argb(242, 24, 30, 42) / (90, 255, 255, 255)):
    // calling Color.argb in the object initializer breaks JVM unit
    // tests, where android.graphics.Color is not mocked.
    private val OVERLAY_BACKGROUND = 0xF2181E2A.toInt()
    private val OVERLAY_BORDER = 0x5AFFFFFF
}
