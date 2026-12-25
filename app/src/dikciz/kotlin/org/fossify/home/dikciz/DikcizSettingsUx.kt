package org.fossify.home.dikciz

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import androidx.annotation.StringRes
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * Plain-language settings UX models (0.56.0 tranche B).
 *
 * Three owner surfaces used to explain nothing: a blocked
 * agenda/contacts widget only opened Data surface settings (and
 * the runtime permission request silently no-oped once Android
 * had permanently denied it), the notification policy was a raw
 * JSON dump plus package/mode typing, and enabling a bridge
 * showed no visible change, prerequisites or test.
 *
 * Everything here is a pure model over already-authoritative
 * state (Android permission flags, [DikcizPrivileged] policy,
 * bridge state): wording, checklist derivation, picker ordering
 * and patch construction. The dialogs in DikcizHomeActivity and
 * the on-widget card render these models and perform the acts
 * (runtime request, app-settings deep link, owner-UI update,
 * bridge test) through the existing phone-only paths. No new
 * authority is created here; a model can describe a missing
 * prerequisite but can never grant it.
 */
internal object DikcizPermissionUx {

    enum class GrantState { Granted, Askable, PermanentlyDenied }

    /** What one tap on the grant affordance should do. */
    enum class Action {
        /** Enrol the domain, then show the Android prompt. */
        EnrolAndRequest,

        /** Show the Android prompt (already enrolled). */
        Request,

        /**
         * Android will not show the prompt again; deep-link to
         * Frecency's Android app settings instead of no-oping.
         */
        OpenAppSettings,

        /** Enrolled and granted; nothing to fix. */
        None,
    }

    data class Domain(
        val domain: String,
        val kind: String,
        val permission: String,
        @StringRes val plainName: Int,
    )

    val CALENDAR = Domain(
        domain = "calendar",
        kind = "agenda",
        permission = "android.permission.READ_CALENDAR",
        plainName = R.string.dikciz_perm_calendar_name,
    )
    val CONTACTS = Domain(
        domain = "contacts",
        kind = "contacts",
        permission = "android.permission.READ_CONTACTS",
        plainName = R.string.dikciz_perm_contacts_name,
    )
    val DOMAINS = listOf(CALENDAR, CONTACTS)

    fun forKind(kind: String): Domain? =
        DOMAINS.firstOrNull { it.kind == kind }

    fun forDomain(domain: String): Domain? =
        DOMAINS.firstOrNull { it.domain == domain }

    /**
     * Android's permission state, honestly distinguished.
     * `shouldShowRequestPermissionRationale` is false both
     * before the first request and after a permanent denial
     * ("don't ask again" / second denial), so the caller must
     * also supply whether a request was ever made. A granted
     * permission is granted regardless of the other flags.
     */
    fun grantState(
        granted: Boolean,
        rationale: Boolean,
        requestedBefore: Boolean,
    ): GrantState = when {
        granted -> GrantState.Granted
        rationale || !requestedBefore -> GrantState.Askable
        else -> GrantState.PermanentlyDenied
    }

    fun action(enrolled: Boolean, state: GrantState): Action =
        when {
            enrolled && state == GrantState.Granted -> Action.None
            state == GrantState.PermanentlyDenied ->
                Action.OpenAppSettings
            enrolled -> Action.Request
            else -> Action.EnrolAndRequest
        }

    /** Button label for [action], or null when ready. */
    fun actionLabel(
        resources: Resources,
        domain: Domain,
        enrolled: Boolean,
        state: GrantState,
    ): String? {
        val name = resources.getString(domain.plainName)
        return when (action(enrolled, state)) {
            Action.None -> null
            Action.OpenAppSettings ->
                resources.getString(R.string.dikciz_perm_open_android_settings)
            Action.Request -> resources.getString(R.string.dikciz_perm_grant, name)
            Action.EnrolAndRequest -> resources.getString(
                if (state == GrantState.Granted) {
                    R.string.dikciz_perm_turn_on_reading
                } else {
                    R.string.dikciz_perm_turn_on_enrol
                },
                name,
            )
        }
    }

    /**
     * Visible granted/not-granted state for the Data surface
     * and the on-widget card. Permanent denial is stated
     * plainly, with where the fix lives, instead of a button
     * that silently does nothing.
     */
    fun statusLine(
        resources: Resources,
        domain: Domain,
        enrolled: Boolean,
        state: GrantState,
    ): String {
        val plain = resources.getString(domain.plainName)
        val name = plain.replaceFirstChar { it.uppercaseChar() }
        val id = when {
            enrolled && state == GrantState.Granted ->
                R.string.dikciz_perm_status_on
            !enrolled && state == GrantState.Granted ->
                R.string.dikciz_perm_status_granted_not_on
            state == GrantState.PermanentlyDenied ->
                R.string.dikciz_perm_status_denied
            enrolled -> R.string.dikciz_perm_status_enrolled
            else -> R.string.dikciz_perm_status_off
        }
        return resources.getString(id, name, plain)
    }

    // ---- requested-before bookkeeping ---------------------------
    //
    // Private prefs only: whether the owner was ever shown the
    // Android prompt for one permission, which is the missing
    // bit that separates "never asked" from "permanently
    // denied". Observing a grant clears the flag, so a later
    // revoke in Android settings (which makes the permission
    // askable again) is not misread as permanent denial.

    private const val PREFERENCES = "frecency_permission_ux"

    fun markRequested(context: Context, permission: String) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(permission, true)
            .apply()
    }

    fun requestedBefore(context: Context, permission: String): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(permission, false)

    /** Live grant state for any permission, from the activity. */
    fun grantState(activity: Activity, permission: String): GrantState {
        val granted = activity.checkSelfPermission(permission) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            activity.getSharedPreferences(
                PREFERENCES, Context.MODE_PRIVATE,
            ).edit().remove(permission).apply()
            return GrantState.Granted
        }
        return grantState(
            granted = false,
            rationale = activity
                .shouldShowRequestPermissionRationale(permission),
            requestedBefore = requestedBefore(activity, permission),
        )
    }

    /** Live grant state for one domain, from the activity. */
    fun grantState(activity: Activity, domain: Domain): GrantState {
        val granted = activity.checkSelfPermission(domain.permission) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            activity.getSharedPreferences(
                PREFERENCES, Context.MODE_PRIVATE,
            ).edit().remove(domain.permission).apply()
            return GrantState.Granted
        }
        return grantState(
            granted = false,
            rationale = activity
                .shouldShowRequestPermissionRationale(domain.permission),
            requestedBefore = requestedBefore(activity, domain.permission),
        )
    }
}

/**
 * Notification-policy picker model: plain labels over
 * [DikcizPrivileged.NotificationPolicy], picker ordering and
 * the exact `privilegedUpdate` patch for one app. Metadata is
 * the default for every app, so choosing it removes the app's
 * entry instead of storing a redundant override.
 */
internal object DikcizNotificationPolicyUx {

    data class AppPolicy(
        val packageName: String,
        val mode: String,
        val replyAllowed: Boolean,
        val actionsAllowed: Boolean,
        val mediaAllowed: Boolean,
    ) {
        /** True when the app follows every default. */
        val isDefault: Boolean
            get() = mode == DikcizPrivileged.MODE_METADATA &&
                !replyAllowed && !actionsAllowed && !mediaAllowed
    }

    data class PickerApp(
        val label: String,
        val packageName: String,
        val configured: Boolean,
        val summary: String,
    )

    fun appPolicy(
        policy: DikcizPrivileged.NotificationPolicy,
        packageName: String,
    ): AppPolicy = AppPolicy(
        packageName = packageName,
        mode = policy.modeFor(packageName),
        replyAllowed = packageName in policy.replyAllowedApps,
        actionsAllowed = packageName in policy.actionAllowedApps,
        mediaAllowed = packageName in policy.mediaAllowedApps,
    )

    /** Every package with any non-default setting. */
    fun configuredPackages(
        policy: DikcizPrivileged.NotificationPolicy,
    ): Set<String> =
        policy.apps.keys + policy.replyAllowedApps +
            policy.actionAllowedApps + policy.mediaAllowedApps

    fun modeLabel(resources: Resources, mode: String): String = resources.getString(
        when (mode) {
            DikcizPrivileged.MODE_FULL -> R.string.dikciz_notif_mode_full
            DikcizPrivileged.MODE_HIDDEN -> R.string.dikciz_notif_mode_hidden
            else -> R.string.dikciz_notif_mode_metadata
        },
    )

    fun modeExplanation(resources: Resources, mode: String): String = resources.getString(
        when (mode) {
            DikcizPrivileged.MODE_FULL -> R.string.dikciz_notif_explain_full
            DikcizPrivileged.MODE_HIDDEN -> R.string.dikciz_notif_explain_hidden
            else -> R.string.dikciz_notif_explain_metadata
        },
    )

    /** One plain line for one app, e.g. for a picker row. */
    fun appSummary(resources: Resources, app: AppPolicy): String {
        if (app.isDefault) {
            return resources.getString(R.string.dikciz_notif_default_summary)
        }
        val extras = listOfNotNull(
            R.string.dikciz_notif_extra_reply.takeIf { app.replyAllowed },
            R.string.dikciz_notif_extra_actions.takeIf { app.actionsAllowed },
            R.string.dikciz_notif_extra_media.takeIf { app.mediaAllowed },
        ).map { resources.getString(it) }
        val mode = modeLabel(resources, app.mode)
        return if (extras.isEmpty()) {
            mode
        } else {
            resources.getString(
                R.string.dikciz_notif_summary_allow, mode, extras.joinToString(", "),
            )
        }
    }

    /**
     * Plain summary of the whole policy — the replacement for
     * the raw JSON dump. [labelFor] resolves a package to its
     * app label (falling back to the package name).
     */
    fun summaryLines(
        resources: Resources,
        policy: DikcizPrivileged.NotificationPolicy,
        labelFor: (String) -> String,
    ): List<String> {
        val configured = configuredPackages(policy)
        if (configured.isEmpty()) {
            return listOf(resources.getString(R.string.dikciz_notif_summary_empty))
        }
        return configured
            .map { packageName ->
                labelFor(packageName) to appPolicy(policy, packageName)
            }
            .sortedBy { it.first.lowercase() }
            .map { (label, app) ->
                resources.getString(
                    R.string.dikciz_notif_summary_line, label, appSummary(resources, app),
                )
            }
    }

    /**
     * Picker rows: search matches label or package; configured
     * apps sort first so existing decisions are findable, then
     * alphabetical. [apps] is label to package; packages that
     * are configured but not launchable (or uninstalled) are
     * included by the caller so their settings stay editable.
     */
    fun pickerApps(
        resources: Resources,
        apps: List<Pair<String, String>>,
        policy: DikcizPrivileged.NotificationPolicy,
        query: String,
    ): List<PickerApp> {
        val needle = query.trim().lowercase()
        return apps
            .distinctBy { it.second }
            .filter { (label, packageName) ->
                needle.isEmpty() ||
                    label.lowercase().contains(needle) ||
                    packageName.lowercase().contains(needle)
            }
            .map { (label, packageName) ->
                val app = appPolicy(policy, packageName)
                PickerApp(
                    label = label,
                    packageName = packageName,
                    configured = !app.isDefault,
                    summary = appSummary(resources, app),
                )
            }
            .sortedWith(
                compareByDescending<PickerApp> { it.configured }
                    .thenBy { it.label.lowercase() }
                    .thenBy { it.packageName },
            )
    }

    /**
     * The `notificationPolicy` section of a `privilegedUpdate`
     * patch applying [updated] over [policy]. The handler
     * replaces each collection wholesale, so the patch carries
     * the full updated collections and preserves every other
     * app; `importantWidgetAddresses` is omitted (untouched).
     */
    fun patch(
        policy: DikcizPrivileged.NotificationPolicy,
        updated: AppPolicy,
    ): JSONObject {
        val apps = policy.apps.toMutableMap()
        if (updated.mode == DikcizPrivileged.MODE_METADATA) {
            apps.remove(updated.packageName)
        } else {
            apps[updated.packageName] = updated.mode
        }
        fun toggled(current: Set<String>, allowed: Boolean): JSONArray {
            val next = current.toMutableSet()
            if (allowed) {
                next += updated.packageName
            } else {
                next -= updated.packageName
            }
            return JSONArray(next.sorted())
        }
        return JSONObject()
            .put(
                "notificationPolicy",
                JSONObject()
                    .put("apps", JSONObject(apps.toMap()))
                    .put(
                        "replyAllowedApps",
                        toggled(policy.replyAllowedApps, updated.replyAllowed),
                    )
                    .put(
                        "actionAllowedApps",
                        toggled(
                            policy.actionAllowedApps,
                            updated.actionsAllowed,
                        ),
                    )
                    .put(
                        "mediaAllowedApps",
                        toggled(policy.mediaAllowedApps, updated.mediaAllowed),
                    ),
            )
    }
}

/**
 * Bridge enablement UX model: for each bridge, what enabling
 * changed, where the surface appears, the prerequisite
 * checklist with honest done/missing/unknown states, and the
 * test the Test button runs (or the plain reason it cannot
 * run yet). Input is assembled by the dialog from bridge
 * state plus live Android checks; this object only derives
 * wording and test plans.
 */
internal object DikcizBridgeUx {

    enum class PrereqState { Done, Missing, Unknown }

    data class Prereq(
        val label: String,
        val state: PrereqState,
        val detail: String = "",
    ) {
        fun line(resources: Resources): String {
            val line = resources.getString(
                when (state) {
                    PrereqState.Done -> R.string.dikciz_prereq_done
                    PrereqState.Missing -> R.string.dikciz_prereq_missing
                    PrereqState.Unknown -> R.string.dikciz_prereq_unknown
                },
                label,
            )
            return if (detail.isEmpty()) {
                line
            } else {
                resources.getString(R.string.dikciz_prereq_with_detail, line, detail)
            }
        }
    }

    enum class TestAction { MuseOpen, TermuxEcho, TaskerRun, ShareInbox }

    data class TestPlan(
        val action: TestAction,
        val label: String,
        /** Plain reason the test cannot run yet, or null. */
        val blockedReason: String?,
    )

    data class Row(
        val bridge: String,
        val title: String,
        val enabled: Boolean,
        val whatChanged: String,
        val whereAppears: String,
        val prereqs: List<Prereq>,
        val test: TestPlan,
    ) {
        fun checklistText(resources: Resources): String =
            prereqs.joinToString("\n") { it.line(resources) }
    }

    /** Live facts the dialog gathers; defaults are "absent". */
    data class Input(
        val corrupt: Boolean = false,
        val termuxEnabled: Boolean = false,
        val termuxInstalled: Boolean = false,
        val termuxPermissionGranted: Boolean = false,
        /**
         * RUN_COMMAND API presence in the installed Termux
         * build (see DikcizBridges.classifyTermuxApi). The
         * Google Play build has no API at all, so the grant
         * route must not be offered for it. Defaults preserve
         * the pre-0.92 grant flow for callers that do not
         * probe; the dialog always probes live.
         */
        val termuxRunCommandApiAvailable: Boolean = true,
        val termuxVariant: String =
            DikcizBridges.TERMUX_VARIANT_RUN_COMMAND,
        val termuxApiDetail: String = "",
        val termuxRoots: List<String> = emptyList(),
        val taskerEnabled: Boolean = false,
        val taskerInstalled: Boolean = false,
        val taskerPermissionGranted: Boolean = false,
        /** Pre-0.98 allowlist names, migration notice only. */
        val taskerLegacyAllowedTasks: List<String> = emptyList(),
        val taskerLegacyInboundEnabled: Boolean = false,
        /** Plain last-run line, or empty when nothing ran yet. */
        val taskerLastRun: String = "",
        /** Read-only proxy pairing/probe posture (cached). */
        val taskerProxyConfigured: Boolean = false,
        val taskerProxyState: String = "not_configured",
        /** T-C write gate/prefix posture (phone-only). */
        val taskerWriteEnabled: Boolean = false,
        val taskerWritePrefix: String =
            DikcizBridges.DEFAULT_TASKER_WRITE_PREFIX,
        val museEnabled: Boolean = false,
        val museInstalled: Boolean = false,
        val museLaunchable: Boolean = false,
        val museShareHandler: Boolean = false,
        val shareEnabled: Boolean = false,
        val shareDestinationLabels: List<String> = emptyList(),
        val shareInboxCount: Int = 0,
    )

    const val TERMUX_ECHO_PATH =
        "/data/data/com.termux/files/usr/bin/echo"
    const val TERMUX_ECHO_TEXT = "frecency-bridge-test"

    /** What one bridge row says about itself (7.5a). */
    enum class State(@StringRes val label: Int) {
        Broken(R.string.dikciz_state_broken),
        Off(R.string.dikciz_state_off),
        NotInstalled(R.string.dikciz_state_on_missing_app),
        CannotRun(R.string.dikciz_state_cannot_run),
        PermissionMissing(R.string.dikciz_state_permission_missing),
        On(R.string.dikciz_state_on),
    }

    fun state(input: Input, bridge: String): State {
        val enabled = when (bridge) {
            DikcizBridges.BRIDGE_TERMUX -> input.termuxEnabled
            DikcizBridges.BRIDGE_TASKER -> input.taskerEnabled
            DikcizBridges.BRIDGE_MUSE -> input.museEnabled
            else -> input.shareEnabled
        }
        return when {
            input.corrupt -> State.Broken
            !enabled -> State.Off
            bridge == DikcizBridges.BRIDGE_TERMUX -> when {
                !input.termuxInstalled -> State.NotInstalled
                !input.termuxRunCommandApiAvailable -> State.CannotRun
                !input.termuxPermissionGranted -> State.PermissionMissing
                else -> State.On
            }
            bridge == DikcizBridges.BRIDGE_TASKER -> when {
                !input.taskerInstalled -> State.NotInstalled
                !input.taskerPermissionGranted -> State.PermissionMissing
                else -> State.On
            }
            bridge == DikcizBridges.BRIDGE_MUSE &&
                !(input.museInstalled && input.museLaunchable) -> State.NotInstalled
            else -> State.On
        }
    }

    /** The one sentence shown while a bridge is on. */
    fun possibleNow(resources: Resources, input: Input, bridge: String): String {
        val sentence = resources.getString(
            when (bridge) {
                DikcizBridges.BRIDGE_TERMUX -> R.string.dikciz_bridge_possible_termux
                DikcizBridges.BRIDGE_TASKER -> R.string.dikciz_bridge_possible_tasker
                DikcizBridges.BRIDGE_MUSE -> R.string.dikciz_bridge_possible_muse
                else -> R.string.dikciz_bridge_possible_share
            },
        )
        return if (state(input, bridge) == State.PermissionMissing) {
            sentence + " " + resources.getString(R.string.dikciz_bridge_possible_permission)
        } else {
            sentence
        }
    }

    fun rows(resources: Resources, input: Input): List<Row> = listOf(
        termuxRow(resources, input),
        taskerRow(resources, input),
        museRow(resources, input),
        shareRow(resources, input),
    )

    fun row(resources: Resources, input: Input, bridge: String): Row =
        rows(resources, input).first { it.bridge == bridge }

    private fun done(value: Boolean): PrereqState =
        if (value) PrereqState.Done else PrereqState.Missing

    private fun enabledPrereq(
        resources: Resources,
        enabled: Boolean,
        title: String,
    ): Prereq = Prereq(
        label = resources.getString(R.string.dikciz_bridge_prereq_turned_on, title),
        state = done(enabled),
    )

    /**
     * RUN_COMMAND belongs to Termux. The grant route and the
     * button exist only when the installed build defines the
     * permission (F-Droid/GitHub); the Google Play build has no
     * RUN_COMMAND API, so the variant explanation replaces both.
     */
    private fun termuxRow(resources: Resources, input: Input): Row {
        fun string(@StringRes id: Int, vararg args: Any) = resources.getString(id, *args)
        val apiMissing = input.termuxInstalled &&
            !input.termuxRunCommandApiAvailable
        val apiDetail = input.termuxApiDetail.ifEmpty {
            DikcizBridges.classifyTermuxApi(
                installed = input.termuxInstalled,
                versionName = if (
                    input.termuxVariant ==
                    DikcizBridges.TERMUX_VARIANT_GOOGLE_PLAY
                ) {
                    "googleplay."
                } else {
                    null
                },
                permissionDefined = false,
                servicePresent = false,
            ).detail
        }
        val blocked = when {
            input.corrupt -> string(R.string.dikciz_bridge_blocked_corrupt)
            !input.termuxEnabled -> string(R.string.dikciz_termux_blocked_off)
            !input.termuxInstalled -> string(R.string.dikciz_termux_blocked_absent)
            apiMissing -> apiDetail
            !input.termuxPermissionGranted -> string(
                R.string.dikciz_termux_blocked_permission,
                string(R.string.dikciz_termux_permission_route),
            )
            else -> null
        }
        val apiPrereqs = if (apiMissing) {
            emptyList()
        } else {
            listOf(
                Prereq(
                    string(R.string.dikciz_termux_prereq_permission),
                    done(input.termuxPermissionGranted),
                    if (input.termuxPermissionGranted) {
                        ""
                    } else {
                        string(R.string.dikciz_termux_permission_route)
                    },
                ),
                Prereq(
                    string(R.string.dikciz_termux_prereq_external),
                    PrereqState.Unknown,
                    string(R.string.dikciz_termux_external_apps_route),
                ),
            )
        }
        return Row(
            bridge = DikcizBridges.BRIDGE_TERMUX,
            title = "Termux",
            enabled = input.termuxEnabled,
            whatChanged = string(
                if (input.termuxEnabled) {
                    R.string.dikciz_termux_changed_on
                } else {
                    R.string.dikciz_termux_changed_off
                },
            ),
            whereAppears = string(
                R.string.dikciz_termux_where,
                input.termuxRoots.joinToString(", ")
                    .ifEmpty { string(R.string.dikciz_bridge_none) },
            ),
            prereqs = listOf(
                enabledPrereq(resources, input.termuxEnabled, "Termux"),
                Prereq(
                    string(R.string.dikciz_termux_prereq_installed),
                    done(input.termuxInstalled),
                ),
                // API presence first: when the installed build
                // has no RUN_COMMAND API (Google Play), this
                // Missing line replaces the permission line —
                // there is no permission to grant.
                Prereq(
                    string(R.string.dikciz_termux_prereq_api),
                    done(input.termuxInstalled && !apiMissing),
                    if (apiMissing) apiDetail else "",
                ),
            ) + apiPrereqs,
            test = TestPlan(
                action = TestAction.TermuxEcho,
                label = string(R.string.dikciz_termux_test),
                blockedReason = blocked,
            ),
        )
    }

    private fun taskerRow(resources: Resources, input: Input): Row {
        fun string(@StringRes id: Int, vararg args: Any) = resources.getString(id, *args)
        val blocked = when {
            input.corrupt -> string(R.string.dikciz_bridge_blocked_corrupt)
            !input.taskerEnabled -> string(R.string.dikciz_tasker_blocked_off)
            !input.taskerInstalled -> string(R.string.dikciz_tasker_blocked_absent)
            !input.taskerPermissionGranted ->
                string(R.string.dikciz_tasker_blocked_permission)
            else -> null
        }
        val notes = listOfNotNull(
            if (input.taskerLegacyAllowedTasks.isEmpty()) {
                null
            } else {
                string(
                    R.string.dikciz_tasker_legacy_tasks,
                    input.taskerLegacyAllowedTasks.joinToString(", "),
                )
            },
            if (input.taskerLegacyInboundEnabled) {
                string(R.string.dikciz_tasker_legacy_inbound)
            } else {
                null
            },
            if (input.taskerLastRun.isEmpty()) {
                null
            } else {
                string(R.string.dikciz_tasker_last_run, input.taskerLastRun)
            },
        )
        return Row(
            bridge = DikcizBridges.BRIDGE_TASKER,
            title = "Tasker",
            enabled = input.taskerEnabled,
            whatChanged = string(
                if (input.taskerEnabled) {
                    R.string.dikciz_tasker_changed_on
                } else {
                    R.string.dikciz_tasker_changed_off
                },
            ),
            whereAppears = (listOf(string(R.string.dikciz_tasker_where)) + notes)
                .joinToString(" "),
            prereqs = listOf(
                enabledPrereq(resources, input.taskerEnabled, "Tasker"),
                Prereq(
                    string(R.string.dikciz_tasker_prereq_installed),
                    done(input.taskerInstalled),
                ),
                Prereq(
                    string(R.string.dikciz_tasker_prereq_permission),
                    done(input.taskerPermissionGranted),
                ),
                Prereq(
                    string(R.string.dikciz_tasker_prereq_external),
                    PrereqState.Unknown,
                    string(R.string.dikciz_tasker_prereq_external_detail),
                ),
                Prereq(
                    string(R.string.dikciz_tasker_prereq_proxy),
                    done(input.taskerProxyConfigured),
                    string(R.string.dikciz_tasker_prereq_proxy_detail, input.taskerProxyState),
                ),
                Prereq(
                    string(R.string.dikciz_tasker_prereq_writes),
                    done(input.taskerWriteEnabled),
                    string(
                        if (input.taskerWriteEnabled) {
                            R.string.dikciz_tasker_writes_on_detail
                        } else {
                            R.string.dikciz_tasker_writes_off_detail
                        },
                        input.taskerWritePrefix,
                    ),
                ),
            ),
            test = TestPlan(
                action = TestAction.TaskerRun,
                label = string(R.string.dikciz_tasker_test),
                blockedReason = blocked,
            ),
        )
    }

    private fun museRow(resources: Resources, input: Input): Row {
        fun string(@StringRes id: Int) = resources.getString(id)
        val blocked = when {
            input.corrupt -> string(R.string.dikciz_bridge_blocked_corrupt)
            !input.museEnabled -> string(R.string.dikciz_muse_blocked_off)
            !input.museInstalled || !input.museLaunchable ->
                string(R.string.dikciz_muse_blocked_absent)
            else -> null
        }
        return Row(
            bridge = DikcizBridges.BRIDGE_MUSE,
            title = "Muse",
            enabled = input.museEnabled,
            whatChanged = string(
                if (input.museEnabled) {
                    R.string.dikciz_muse_changed_on
                } else {
                    R.string.dikciz_muse_changed_off
                },
            ),
            whereAppears = string(R.string.dikciz_muse_where),
            prereqs = listOf(
                enabledPrereq(resources, input.museEnabled, "Muse"),
                Prereq(
                    string(R.string.dikciz_muse_prereq_installed),
                    done(input.museInstalled && input.museLaunchable),
                ),
                Prereq(
                    string(R.string.dikciz_muse_prereq_share),
                    if (input.museShareHandler) {
                        PrereqState.Done
                    } else {
                        PrereqState.Unknown
                    },
                    if (input.museShareHandler) {
                        ""
                    } else {
                        string(R.string.dikciz_muse_prereq_share_detail)
                    },
                ),
            ),
            test = TestPlan(
                action = TestAction.MuseOpen,
                label = string(R.string.dikciz_muse_test),
                blockedReason = blocked,
            ),
        )
    }

    private fun shareRow(resources: Resources, input: Input): Row {
        fun string(@StringRes id: Int) = resources.getString(id)
        val title = string(R.string.dikciz_bridge_share_title)
        val blocked = when {
            input.corrupt -> string(R.string.dikciz_bridge_blocked_corrupt)
            !input.shareEnabled -> string(R.string.dikciz_share_blocked_off)
            else -> null
        }
        return Row(
            bridge = DikcizBridges.BRIDGE_SHARE,
            title = title,
            enabled = input.shareEnabled,
            whatChanged = string(
                if (input.shareEnabled) {
                    R.string.dikciz_share_changed_on
                } else {
                    R.string.dikciz_share_changed_off
                },
            ),
            whereAppears = resources.getString(
                R.string.dikciz_share_where,
                input.shareDestinationLabels
                    .joinToString(", ")
                    .ifEmpty { string(R.string.dikciz_bridge_none) },
            ),
            prereqs = listOf(
                enabledPrereq(resources, input.shareEnabled, title),
                Prereq(
                    string(R.string.dikciz_share_prereq_destination),
                    done(input.shareDestinationLabels.isNotEmpty()),
                ),
            ),
            test = TestPlan(
                action = TestAction.ShareInbox,
                label = string(R.string.dikciz_share_test),
                blockedReason = blocked,
            ),
        )
    }

    /** Plain share-inbox state, including the empty state. */
    fun shareInboxText(resources: Resources, count: Int): String = when {
        count <= 0 -> resources.getString(R.string.dikciz_share_inbox_empty)
        count == 1 -> resources.getString(R.string.dikciz_share_inbox_one)
        else -> resources.getString(R.string.dikciz_share_inbox_many, count)
    }

    /** Plain result line for a finished bridge test. */
    fun testResultText(
        resources: Resources,
        action: TestAction,
        result: JSONObject?,
        error: String?,
    ): String {
        if (error != null) return resources.getString(R.string.dikciz_test_failed, error)
        return when (action) {
            TestAction.MuseOpen ->
                resources.getString(R.string.dikciz_test_muse_passed)
            TestAction.TermuxEcho -> {
                val stdout = result?.optString("stdout").orEmpty()
                when {
                    result?.optBoolean("externalAppsDisabled") == true ->
                        resources.getString(
                            R.string.dikciz_test_termux_refused,
                            resources.getString(R.string.dikciz_termux_external_apps_route),
                        )
                    stdout.contains(TERMUX_ECHO_TEXT) -> resources.getString(
                        R.string.dikciz_test_termux_passed, TERMUX_ECHO_TEXT,
                    )
                    result?.optString("state") == "timeout" ->
                        resources.getString(R.string.dikciz_test_termux_timeout)
                    else -> resources.getString(
                        R.string.dikciz_test_termux_state,
                        result?.optString("state")?.ifEmpty { null }
                            ?: resources.getString(R.string.dikciz_test_state_unknown),
                    )
                }
            }
            TestAction.TaskerRun -> resources.getString(
                R.string.dikciz_test_tasker_sent,
                result?.optString("taskName").orEmpty(),
            )
            TestAction.ShareInbox ->
                shareInboxText(resources, result?.optInt("count") ?: 0)
        }
    }
}
