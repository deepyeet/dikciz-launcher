package org.fossify.home.dikciz

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * Assisted Tasker persist (T3-3, B13). Tasker config writes through
 * the proxy land in Tasker's running copy only (`persisted=false` on
 * taskerPut/Delete/Import); the editor saves on a clean exit. This
 * command performs that exit visibly and honestly: launch Tasker,
 * observe it foreground, refuse on any unexpected dialog, then Back
 * out at most twice, stopping as soon as the observed foreground
 * leaves Tasker. The foreground is re-observed immediately before
 * each Back dispatch, so a Back can never land in another app the
 * owner switched to during the settle. It never clicks unknown
 * buttons and never claims
 * the save itself was verified: success is
 * `persisted="unverified_editor_exit"` with `verifiedBackExit=true`.
 *
 * Gates, all required, none cached: Tasker bridge gate, the
 * separate phone-only Tasker write gate, the accessibility second
 * gate plus a connected accessibility service, and an unlocked,
 * interactive device. Remote actors additionally complete a
 * two-phase owner-visible confirmation through [DikcizPolicy]
 * (phase 1 creates the pending confirmation and returns its id;
 * the owner approves on the phone; phase 2 presents `confirmId`).
 * A direct owner-UI call bypasses phase 1 intentionally: the owner
 * is physically on the phone. Nesting inside jobStart, sequence or
 * batch is refused (interactive owner-visible UI cannot run as a
 * background or batched step).
 *
 * Physical-device acceptance is OWED (REVIEW.md section 7.2): the
 * sequence below is unit-tested against a fake UI adapter only.
 */
internal object DikcizTaskerPersist {
    const val TYPE = "taskerPersist"
    const val TOOL = "frecency_tasker_persist"
    const val KEY_CONFIRM_ID = "confirmId"
    const val KEY_DRY_RUN = "dryRun"
    const val KEY_TIMEOUT_MILLISECONDS = "timeoutMs"
    const val DEFAULT_TIMEOUT_MILLISECONDS = 20_000
    const val MINIMUM_TIMEOUT_MILLISECONDS = 5_000
    const val MAXIMUM_TIMEOUT_MILLISECONDS = 60_000

    private const val SETTLE_MILLISECONDS = 1_200L
    private const val BACK_SETTLE_MILLISECONDS = 1_000L
    private const val POLL_INTERVAL_MILLISECONDS = 250L
    private const val MAXIMUM_BACK_PRESSES = 2

    val TASKER_PACKAGES = setOf(
        DikcizBridges.TASKER_PACKAGE,
        DikcizBridges.TASKER_PACKAGE_MARKET,
    )

    /**
     * Fixed canonical binding for both confirmation phases: the
     * digest covers only the command identity, so `confirmId`,
     * `timeoutMs`, `dryRun`, `requestId` and
     * `autoRequestPermissions` can never make phase 1 and phase 2
     * disagree (B13).
     */
    val bindingDigest: String = DikcizCanonicalJson.sha256Hex(
        "{\"command\":\"taskerPersist\"}".toByteArray(Charsets.UTF_8),
    )

    fun validate(request: JSONObject) {
        if (request.has(KEY_CONFIRM_ID)) {
            val confirmId = request.opt(KEY_CONFIRM_ID)
            if (confirmId !is String || confirmId.isBlank() ||
                confirmId.length > 64 ||
                confirmId.any(Char::isISOControl)
            ) {
                DikcizNativeCommands.invalid(
                    "confirmId must be a bounded string",
                )
            }
        }
        if (request.has(KEY_DRY_RUN) &&
            request.opt(KEY_DRY_RUN) !is Boolean
        ) {
            DikcizNativeCommands.invalid("dryRun must be boolean")
        }
        if (request.has(KEY_TIMEOUT_MILLISECONDS)) {
            val timeout = request.opt(KEY_TIMEOUT_MILLISECONDS)
            if ((timeout !is Int && timeout !is Long) ||
                (timeout as Number).toLong() !in
                MINIMUM_TIMEOUT_MILLISECONDS.toLong()..
                MAXIMUM_TIMEOUT_MILLISECONDS.toLong()
            ) {
                DikcizNativeCommands.invalid(
                    "timeoutMs must be " +
                        "$MINIMUM_TIMEOUT_MILLISECONDS.." +
                        "$MAXIMUM_TIMEOUT_MILLISECONDS",
                )
            }
        }
        if (request.optBoolean(KEY_DRY_RUN, false) &&
            request.has(KEY_CONFIRM_ID)
        ) {
            DikcizNativeCommands.invalid(
                "dryRun does not accept confirmId",
            )
        }
    }

    /** The four B13 preconditions, probed fresh per call. */
    data class Preconditions(
        val taskerBridgeEnabled: Boolean,
        val taskerWriteEnabled: Boolean,
        val accessibilityGateEnabled: Boolean,
        val accessibilityConnected: Boolean,
        val unlockedInteractive: Boolean,
        /** Gate failures beyond the booleans (corrupt, suspended). */
        val gateBlockers: List<String> = emptyList(),
    ) {
        val blockers: List<String>
            get() = buildList {
                if (!taskerBridgeEnabled) add("tasker_bridge_disabled")
                if (!taskerWriteEnabled) add("tasker_write_disabled")
                if (!accessibilityGateEnabled) {
                    add("accessibility_gate_disabled")
                }
                if (!accessibilityConnected) {
                    add("accessibility_not_connected")
                }
                if (!unlockedInteractive) add("device_locked_or_asleep")
                addAll(gateBlockers)
            }

        val ready: Boolean get() = blockers.isEmpty()

        fun toJson(): JSONObject = JSONObject()
            .put("taskerBridgeEnabled", taskerBridgeEnabled)
            .put("taskerWriteEnabled", taskerWriteEnabled)
            .put("accessibilityGateEnabled", accessibilityGateEnabled)
            .put("accessibilityConnected", accessibilityConnected)
            .put("unlockedInteractive", unlockedInteractive)
    }

    /**
     * Result of looking for an unexpected dialog. [Unavailable]
     * ("could not look": no window list, accessibility refused)
     * is distinct from [Clear] and aborts the sequence: Backing
     * blind into a dialog nobody could see is not acceptable.
     */
    sealed interface DialogCheck {
        data object Clear : DialogCheck
        data class Present(val detail: String) : DialogCheck
        data object Unavailable : DialogCheck
    }

    /** Visible-UI operations, faked in unit tests. */
    interface UiAdapter {
        /** Launch Tasker visibly; returns its package or null. */
        fun launchTasker(): String?

        /** Observed foreground package, or null when unobservable. */
        fun foregroundPackage(): String?

        /**
         * Look for an unexpected modal or permission dialog.
         * Never clicked; [DialogCheck.Unavailable] aborts.
         */
        fun unexpectedDialog(): DialogCheck

        /** Dispatch GLOBAL_ACTION_BACK; true when accepted. */
        fun pressBack(): Boolean

        fun isUnlockedInteractive(): Boolean

        fun sleep(milliseconds: Long)
    }

    fun execute(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizBridges.attach(context)
        DikcizPrivileged.attach(context)
        return executeWith(
            request = request,
            actor = actor,
            preconditions = probePreconditions(context, actor),
            ui = AndroidUiAdapter(context, actor),
        )
    }

    private fun probePreconditions(
        context: Context,
        actor: DikcizActor?,
    ): Preconditions {
        val gateBlockers = mutableListOf<String>()
        // requireBridge adds corrupt-state and dormant-holder
        // suspension on top of the enabled boolean; a failure is a
        // named blocker, not a weaker re-derived check.
        try {
            DikcizBridges.requireBridge(
                actor, DikcizBridges.BRIDGE_TASKER,
            )
        } catch (exception: DikcizAutomationRequestException) {
            if (exception.code != DikcizBridges.ERROR_DISABLED) {
                gateBlockers += exception.code
            }
        }
        try {
            DikcizBridges.requireTaskerWriteGate()
        } catch (exception: DikcizAutomationRequestException) {
            if (exception.code != "tasker_write_disabled") {
                gateBlockers += exception.code
            }
        }
        if (!DikcizPrivileged.accessibilityAllowed(actor)) {
            gateBlockers += "accessibility_gate_refused"
        }
        val bridges = DikcizBridges.state()
        val keyguard =
            context.getSystemService(KeyguardManager::class.java)
        val power = context.getSystemService(PowerManager::class.java)
        return Preconditions(
            taskerBridgeEnabled = bridges.tasker.enabled,
            taskerWriteEnabled = bridges.taskerWriteEnabled,
            accessibilityGateEnabled =
                !DikcizPrivileged.isCorrupt() &&
                    DikcizPrivileged.state().accessibility.enabled,
            // No isConnected() symbol exists on the service; a
            // connected service is the only source of an observed
            // foreground package, and the unlocked precondition
            // guarantees something is foreground to observe.
            accessibilityConnected =
                DikcizAccessibilityAutomation.foregroundPackage() != null,
            unlockedInteractive = keyguard?.isKeyguardLocked == false &&
                power?.isInteractive == true,
            gateBlockers = gateBlockers.distinct(),
        )
    }

    internal fun executeWith(
        request: JSONObject,
        actor: DikcizActor?,
        preconditions: Preconditions,
        ui: UiAdapter,
    ): JSONObject {
        validate(request)
        val dryRun = request.optBoolean(KEY_DRY_RUN, false)
        val timeoutMs = request.optInt(
            KEY_TIMEOUT_MILLISECONDS, DEFAULT_TIMEOUT_MILLISECONDS,
        )
        val base = JSONObject()
            .put("preconditions", preconditions.toJson())
            .put("blockers", JSONArray(preconditions.blockers))
            .put("dryRun", dryRun)

        // Nesting and actor-shape refusal, defense in depth behind
        // the jobStart/sequence/batch validators: a job wrapper in
        // the lineage, or any non-token, non-owner-UI effective
        // actor, never drives the editor.
        val lineage = actor?.lineage.orEmpty()
        val effectiveKind = actor?.effective?.kind
        if (actor == null ||
            lineage.any { it.kind == DikcizActorKind.Job } ||
            effectiveKind !in setOf(
                DikcizActorKind.OwnerUi,
                DikcizActorKind.OwnerToken,
                DikcizActorKind.ScopedToken,
            )
        ) {
            return base.put("outcome", "blocked")
                .put("persisted", false)
                .put(
                    "detail",
                    "taskerPersist is interactive owner-visible UI " +
                        "work; it cannot run inside a job, sequence " +
                        "or batch, or for placed content",
                )
        }

        if (dryRun) {
            return base.put("outcome", "dry_run")
                .put("ready", preconditions.ready)
                .put("persisted", false)
                .put(
                    "detail",
                    "preconditions only; no confirmation created, " +
                        "Tasker not launched",
                )
        }
        if (!preconditions.ready) {
            return base.put("outcome", "blocked")
                .put("persisted", false)
        }

        val ownerOnPhone = actor.kind == DikcizActorKind.OwnerUi &&
            lineage.all { it.isOwner }
        if (!ownerOnPhone) {
            val confirmId = request.optString(KEY_CONFIRM_ID)
                .ifEmpty { null }
            if (confirmId == null) {
                val pending = DikcizPolicy.createToolConfirmation(
                    actorId = actor.policyKey,
                    commandType = TYPE,
                    bindingDigest = bindingDigest,
                    summary = "taskerPersist: open Tasker and Back " +
                        "out of the editor so Tasker saves its " +
                        "configuration, requested by " +
                        actor.effective.label,
                ) ?: return base.put("outcome", "blocked")
                    .put("persisted", false)
                    .put(
                        "detail",
                        "too many pending owner confirmations; " +
                            "approve or deny one on the phone first",
                    )
                return base.put("outcome", "confirmation_required")
                    .put("persisted", false)
                    .put("confirmId", pending.id)
                    .put("confirmationExpiresAt", pending.expiresAt)
                    .put(
                        "detail",
                        "approve the confirmation on the phone, " +
                            "then call again with confirmId within " +
                            "120 seconds of approval",
                    )
            }
            val consumed = DikcizPolicy.consumeToolConfirmation(
                confirmId = confirmId,
                actorId = actor.policyKey,
                commandType = TYPE,
                bindingDigest = bindingDigest,
            )
            if (consumed != DikcizPolicy.ConsumeResult.CONSUMED) {
                return base.put("outcome", "confirmation_invalid")
                    .put("persisted", false)
                    .put("confirmationResult", consumed.name.lowercase())
                    .put(
                        "detail",
                        "confirmation was not consumed; start again " +
                            "without confirmId for a fresh approval",
                    )
            }
        }

        return runVisibleSequence(base, ui, timeoutMs)
    }

    private fun runVisibleSequence(
        base: JSONObject,
        ui: UiAdapter,
        timeoutMs: Int,
    ): JSONObject {
        if (!ui.isUnlockedInteractive()) {
            return base.put("outcome", "blocked")
                .put("persisted", false)
                .put(
                    "blockers",
                    JSONArray(listOf("device_locked_or_asleep")),
                )
        }
        val launched = ui.launchTasker()
            ?: return base.put("outcome", "failed_open_tasker")
                .put("persisted", false)
                .put("verifiedBackExit", false)
                .put("observedPackage", JSONObject.NULL)
                .put("detail", "Tasker is not installed or launchable")

        // Poll for observed Tasker foreground, at most half the
        // budget; the rest is settle and Back observation.
        val pollBudgetMs = timeoutMs / 2L
        var waitedMs = 0L
        var observed = ui.foregroundPackage()
        while (observed !in TASKER_PACKAGES &&
            waitedMs < pollBudgetMs
        ) {
            ui.sleep(POLL_INTERVAL_MILLISECONDS)
            waitedMs += POLL_INTERVAL_MILLISECONDS
            observed = ui.foregroundPackage()
        }
        if (observed !in TASKER_PACKAGES) {
            return base.put("outcome", "failed_open_tasker")
                .put("persisted", false)
                .put("verifiedBackExit", false)
                .put("observedPackage", observed ?: JSONObject.NULL)
                .put(
                    "detail",
                    "Tasker ($launched) did not become the " +
                        "observed foreground app",
                )
        }

        ui.sleep(SETTLE_MILLISECONDS)
        dialogAbort(
            base, ui.unexpectedDialog(), observed, backPresses = 0,
            presentDetail = "unexpected dialog in Tasker; " +
                "nothing was clicked, resolve it on the phone",
        )?.let { return it }

        var backPresses = 0
        while (backPresses < MAXIMUM_BACK_PRESSES) {
            // F1: re-observe the foreground immediately before
            // dispatching Back. The owner may have switched away
            // during the settle (or between Backs); a Back sent
            // on a stale observation would navigate inside the
            // owner's current app. If a Back was already sent,
            // foreground having since left Tasker is the success
            // observation, same as the post-Back check below.
            observed = ui.foregroundPackage()
            if (observed !in TASKER_PACKAGES) {
                if (backPresses > 0) {
                    return persistCompleted(
                        base, observed, backPresses,
                    )
                }
                return base.put("outcome", "blocked")
                    .put("persisted", false)
                    .put("verifiedBackExit", false)
                    .put(
                        "observedPackage",
                        observed ?: JSONObject.NULL,
                    )
                    .put("backPresses", 0)
                    .put(
                        "blockers",
                        JSONArray(
                            listOf("foreground_left_tasker"),
                        ),
                    )
                    .put(
                        "detail",
                        "foreground left Tasker before any Back " +
                            "was sent; nothing was pressed, " +
                            "resolve it on the phone and retry",
                    )
            }
            if (!ui.isUnlockedInteractive()) {
                return base.put("outcome", "blocked")
                    .put("persisted", false)
                    .put("verifiedBackExit", false)
                    .put("observedPackage", observed)
                    .put("backPresses", backPresses)
                    .put(
                        "blockers",
                        JSONArray(listOf("device_locked_or_asleep")),
                    )
            }
            if (!ui.pressBack()) {
                return base.put("outcome", "failed_exit_tasker")
                    .put("persisted", false)
                    .put("verifiedBackExit", false)
                    .put("observedPackage", observed)
                    .put("backPresses", backPresses)
                    .put("detail", "GLOBAL_ACTION_BACK was rejected")
            }
            backPresses += 1
            ui.sleep(BACK_SETTLE_MILLISECONDS)
            observed = ui.foregroundPackage()
            // Observed-state stop condition (B13): as soon as the
            // foreground leaves Tasker, no further Back is sent,
            // so the press can never land in another app.
            if (observed !in TASKER_PACKAGES) {
                return persistCompleted(base, observed, backPresses)
            }
            dialogAbort(
                base, ui.unexpectedDialog(), observed, backPresses,
                presentDetail = "dialog appeared after Back; " +
                    "nothing was clicked, resolve it on the phone",
            )?.let { return it }
        }
        return base.put("outcome", "failed_exit_tasker")
            .put("persisted", false)
            .put("verifiedBackExit", false)
            .put("observedPackage", observed)
            .put("backPresses", backPresses)
            .put(
                "detail",
                "still in Tasker after $MAXIMUM_BACK_PRESSES Back " +
                    "presses; no further input sent",
            )
    }

    private fun persistCompleted(
        base: JSONObject,
        observed: String?,
        backPresses: Int,
    ): JSONObject = base.put("outcome", "persist_completed")
        .put("persisted", "unverified_editor_exit")
        .put("verifiedBackExit", true)
        .put("observedPackage", observed ?: JSONObject.NULL)
        .put("backPresses", backPresses)
        .put(
            "detail",
            "Tasker editor exited via Back; whether " +
                "Tasker wrote its configuration is not " +
                "independently verified",
        )

    /**
     * Abort outcome for a dialog check, or null when clear.
     * [DialogCheck.Unavailable] fails closed: not being able to
     * look is never treated as "no dialog".
     */
    private fun dialogAbort(
        base: JSONObject,
        check: DialogCheck,
        observed: String?,
        backPresses: Int,
        presentDetail: String,
    ): JSONObject? = when (check) {
        DialogCheck.Clear -> null
        is DialogCheck.Present -> base
            .put("outcome", "blocked_by_dialog")
            .put("persisted", false)
            .put("verifiedBackExit", false)
            .put("observedPackage", observed)
            .put("backPresses", backPresses)
            .put("dialog", check.detail)
            .put("detail", presentDetail)
        DialogCheck.Unavailable -> base
            .put("outcome", "blocked")
            .put("persisted", false)
            .put("verifiedBackExit", false)
            .put("observedPackage", observed)
            .put("backPresses", backPresses)
            .put(
                "blockers",
                JSONArray(listOf("dialog_check_unavailable")),
            )
            .put(
                "detail",
                "could not inspect Tasker's windows for a " +
                    "dialog; no further input sent, resolve " +
                    "it on the phone and retry",
            )
    }

    private class AndroidUiAdapter(
        private val context: Context,
        private val actor: DikcizActor?,
    ) : UiAdapter {
        override fun launchTasker(): String? {
            val packageName = TASKER_PACKAGES.firstOrNull { candidate ->
                context.packageManager
                    .getLaunchIntentForPackage(candidate) != null
            } ?: return null
            val intent = context.packageManager
                .getLaunchIntentForPackage(packageName)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?: return null
            return try {
                context.startActivity(intent)
                DikcizGraphSessionHooks.notifyUnknownStart()
                packageName
            } catch (_: RuntimeException) {
                null
            }
        }

        override fun foregroundPackage(): String? =
            DikcizAccessibilityAutomation.foregroundPackage()

        override fun unexpectedDialog(): DialogCheck {
            // Fail closed: a refused or unavailable window list
            // is Unavailable, never Clear.
            val windows = try {
                DikcizAccessibilityAutomation.windowsSummary(actor)
            } catch (_: DikcizAutomationRequestException) {
                null
            } ?: return DialogCheck.Unavailable
            for (index in 0 until windows.length()) {
                val window = windows.optJSONObject(index) ?: continue
                val windowPackage = window.optString("packageName")
                val rootClass = window.optString("rootClassName")
                val permissionDialog = windowPackage in setOf(
                    "com.google.android.permissioncontroller",
                    "com.android.permissioncontroller",
                    "com.android.packageinstaller",
                )
                val taskerDialog = windowPackage in TASKER_PACKAGES &&
                    rootClass.contains("Dialog")
                if (permissionDialog || taskerDialog) {
                    return DialogCheck.Present(
                        "$windowPackage $rootClass".trim(),
                    )
                }
            }
            return DialogCheck.Clear
        }

        override fun pressBack(): Boolean = try {
            DikcizAccessibilityAutomation.performGlobalAction(
                "back", actor,
            ).optString("outcome") == "executed"
        } catch (_: DikcizAutomationRequestException) {
            false
        }

        override fun isUnlockedInteractive(): Boolean {
            val keyguard =
                context.getSystemService(KeyguardManager::class.java)
            val power =
                context.getSystemService(PowerManager::class.java)
            return keyguard?.isKeyguardLocked == false &&
                power?.isInteractive == true
        }

        override fun sleep(milliseconds: Long) {
            Thread.sleep(milliseconds)
        }
    }
}
