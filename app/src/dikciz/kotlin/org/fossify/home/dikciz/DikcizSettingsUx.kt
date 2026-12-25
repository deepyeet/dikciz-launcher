package org.fossify.home.dikciz

import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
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
        val plainName: String,
    )

    val CALENDAR = Domain(
        domain = "calendar",
        kind = "agenda",
        permission = "android.permission.READ_CALENDAR",
        plainName = "calendar",
    )
    val CONTACTS = Domain(
        domain = "contacts",
        kind = "contacts",
        permission = "android.permission.READ_CONTACTS",
        plainName = "contacts",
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
        domain: Domain,
        enrolled: Boolean,
        state: GrantState,
    ): String? = when (action(enrolled, state)) {
        Action.None -> null
        Action.OpenAppSettings -> "Open Android settings"
        Action.Request ->
            "Grant ${domain.plainName} permission"
        Action.EnrolAndRequest ->
            if (state == GrantState.Granted) {
                "Turn on ${domain.plainName} reading"
            } else {
                "Turn on ${domain.plainName} reading " +
                    "(enrol + permission)"
            }
    }

    /**
     * Visible granted/not-granted state for the Data surface
     * and the on-widget card. Permanent denial is stated
     * plainly, with where the fix lives, instead of a button
     * that silently does nothing.
     */
    fun statusLine(
        domain: Domain,
        enrolled: Boolean,
        state: GrantState,
    ): String {
        val name = domain.plainName.replaceFirstChar {
            it.uppercaseChar()
        }
        return when {
            enrolled && state == GrantState.Granted ->
                "$name: on — enrolled, Android permission " +
                    "granted. Widgets with consent can read it."
            !enrolled && state == GrantState.Granted ->
                "$name: Android permission granted, but " +
                    "reading is not turned on for widgets yet."
            state == GrantState.PermanentlyDenied ->
                "$name: Android permission permanently denied. " +
                    "Android won't show the permission prompt " +
                    "again; allow ${domain.plainName} for " +
                    "Frecency in Android settings " +
                    "(Permissions) to fix this."
            enrolled ->
                "$name: turned on for widgets, but the " +
                    "Android ${domain.plainName} permission " +
                    "is not granted yet."
            else ->
                "$name: off — not turned on for widgets and " +
                    "the Android permission is not granted."
        }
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

    fun modeLabel(mode: String): String = when (mode) {
        DikcizPrivileged.MODE_FULL -> "Full text"
        DikcizPrivileged.MODE_HIDDEN -> "Hidden"
        else -> "Metadata only"
    }

    fun modeExplanation(mode: String): String = when (mode) {
        DikcizPrivileged.MODE_FULL ->
            "Muse can read this app's notification title " +
                "and text."
        DikcizPrivileged.MODE_HIDDEN ->
            "This app's notifications are invisible to Muse."
        else ->
            "Muse sees only that a notification arrived " +
                "(app, time, category) — never its title " +
                "or text. This is the default for every app."
    }

    /** One plain line for one app, e.g. for a picker row. */
    fun appSummary(app: AppPolicy): String {
        if (app.isDefault) return "Metadata only (default)"
        val extras = listOfNotNull(
            "reply".takeIf { app.replyAllowed },
            "actions".takeIf { app.actionsAllowed },
            "media".takeIf { app.mediaAllowed },
        )
        return modeLabel(app.mode) +
            if (extras.isEmpty()) {
                ""
            } else {
                " · allow " + extras.joinToString(", ")
            }
    }

    /**
     * Plain summary of the whole policy — the replacement for
     * the raw JSON dump. [labelFor] resolves a package to its
     * app label (falling back to the package name).
     */
    fun summaryLines(
        policy: DikcizPrivileged.NotificationPolicy,
        labelFor: (String) -> String,
    ): List<String> {
        val configured = configuredPackages(policy)
        if (configured.isEmpty()) {
            return listOf(
                "Every app is Metadata only (the default). " +
                    "No app allows reply, actions or media.",
            )
        }
        return configured
            .map { packageName ->
                labelFor(packageName) to appPolicy(policy, packageName)
            }
            .sortedBy { it.first.lowercase() }
            .map { (label, app) -> "$label — ${appSummary(app)}" }
    }

    /**
     * Picker rows: search matches label or package; configured
     * apps sort first so existing decisions are findable, then
     * alphabetical. [apps] is label to package; packages that
     * are configured but not launchable (or uninstalled) are
     * included by the caller so their settings stay editable.
     */
    fun pickerApps(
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
                    summary = appSummary(app),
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
        fun line(): String {
            val prefix = when (state) {
                PrereqState.Done -> "Done"
                PrereqState.Missing -> "Missing"
                PrereqState.Unknown -> "Unknown"
            }
            return "$prefix: $label" +
                if (detail.isEmpty()) "" else " — $detail"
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
        fun checklistText(): String =
            prereqs.joinToString("\n") { it.line() }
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

    /**
     * The RUN_COMMAND grant route, stated plainly: Frecency
     * can ask Android to show the prompt, but the permission
     * is Termux's — if Android shows no prompt and does not
     * list it under Frecency's permissions, Frecency cannot
     * grant it from its own UI. Only shown when the installed
     * Termux build actually defines the permission
     * (F-Droid/GitHub); the Google Play build has no
     * RUN_COMMAND API, so this route (and the grant button)
     * is replaced by the variant explanation.
     */
    const val TERMUX_PERMISSION_ROUTE =
        "Tap \"Grant Termux permission\" and Android should " +
            "ask. If no prompt appears and RUN_COMMAND is not " +
            "listed under Android Settings > Apps > Frecency " +
            "> Permissions (or Additional permissions), " +
            "Frecency cannot grant it from its own UI — it is " +
            "Termux's permission, and only Android can grant " +
            "it (last resort: adb shell pm grant " +
            "eu.psyb0t.dikciz.launcher " +
            "com.termux.permission.RUN_COMMAND)."

    const val TERMUX_EXTERNAL_APPS_ROUTE =
        "In Termux, set allow-external-apps=true in " +
            "~/.termux/termux.properties and restart Termux. " +
            "Frecency cannot read that file, so this stays " +
            "\"Unknown\" until a test run proves it."

    fun rows(input: Input): List<Row> = listOf(
        termuxRow(input),
        taskerRow(input),
        museRow(input),
        shareRow(input),
    )

    fun row(input: Input, bridge: String): Row =
        rows(input).first { it.bridge == bridge }

    private fun enabledPrereq(
        enabled: Boolean,
        title: String,
    ): Prereq = Prereq(
        label = "$title bridge turned on here",
        state = if (enabled) PrereqState.Done else PrereqState.Missing,
    )

    private fun termuxRow(input: Input): Row {
        // No RUN_COMMAND API (Google Play Termux): the grant
        // route is futile — no dialog, no toggle, pm grant
        // fails "Unknown permission". Explain in place and
        // never offer the grant button for it (the dialog
        // hides it when termuxRunCommandApiAvailable is
        // false).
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
            input.corrupt ->
                "Bridge state is corrupt; reset it below first."
            !input.termuxEnabled ->
                "Turn the Termux bridge on first."
            !input.termuxInstalled ->
                "Termux is not installed (or not visible)."
            apiMissing -> apiDetail
            !input.termuxPermissionGranted ->
                "RUN_COMMAND permission is not granted yet. " +
                    TERMUX_PERMISSION_ROUTE
            else -> null
        }
        return Row(
            bridge = DikcizBridges.BRIDGE_TERMUX,
            title = "Termux",
            enabled = input.termuxEnabled,
            whatChanged = if (input.termuxEnabled) {
                "On: Muse (with an explicit Termux grant) can " +
                    "run commands in Termux under the allowed " +
                    "roots below. Nothing changes on the home " +
                    "screen."
            } else {
                "Off: no command can run in Termux through " +
                    "Frecency, whatever grants exist."
            },
            whereAppears =
                "Nowhere visible — it is a command surface for " +
                    "Muse, not a home-screen feature. " +
                    "Allowed roots: " +
                    input.termuxRoots.joinToString(", ")
                        .ifEmpty { "(none)" } + ".",
            prereqs = listOf(
                enabledPrereq(input.termuxEnabled, "Termux"),
                Prereq(
                    "Termux app installed",
                    if (input.termuxInstalled) {
                        PrereqState.Done
                    } else {
                        PrereqState.Missing
                    },
                ),
                // API presence first: when the installed build
                // has no RUN_COMMAND API (Google Play), this
                // Missing line replaces the permission line —
                // there is no permission to grant.
                Prereq(
                    "Termux build with RUN_COMMAND API " +
                        "(F-Droid/GitHub build)",
                    when {
                        !input.termuxInstalled ->
                            PrereqState.Missing
                        apiMissing -> PrereqState.Missing
                        else -> PrereqState.Done
                    },
                    if (apiMissing) apiDetail else "",
                ),
            ) + if (apiMissing) {
                emptyList()
            } else {
                listOf(
                    Prereq(
                        "RUN_COMMAND permission granted to Frecency",
                        if (input.termuxPermissionGranted) {
                            PrereqState.Done
                        } else {
                            PrereqState.Missing
                        },
                        if (input.termuxPermissionGranted) {
                            ""
                        } else {
                            TERMUX_PERMISSION_ROUTE
                        },
                    ),
                    Prereq(
                        "allow-external-apps=true in Termux",
                        PrereqState.Unknown,
                        TERMUX_EXTERNAL_APPS_ROUTE,
                    ),
                )
            },
            test = TestPlan(
                action = TestAction.TermuxEcho,
                label = "Test: run echo in Termux",
                blockedReason = blocked,
            ),
        )
    }

    private fun taskerRow(input: Input): Row {
        val blocked = when {
            input.corrupt ->
                "Bridge state is corrupt; reset it below first."
            !input.taskerEnabled ->
                "Turn the Tasker bridge on first."
            !input.taskerInstalled ->
                "Tasker is not installed (or not visible)."
            !input.taskerPermissionGranted ->
                "Tasker run permission is not granted yet. " +
                    "Tap \"Grant Tasker permission\"; if " +
                    "Android shows no prompt, allow it under " +
                    "Android Settings > Apps > Frecency > " +
                    "Permissions."
            else -> null
        }
        val legacyNote = buildString {
            if (input.taskerLegacyAllowedTasks.isNotEmpty()) {
                append(
                    "These tasks were allowlisted before " +
                        "0.98.0: " +
                        input.taskerLegacyAllowedTasks
                            .joinToString(", ") +
                        ". The bridge now runs any named " +
                        "task; the gate above is the control.",
                )
            }
            if (input.taskerLegacyInboundEnabled) {
                if (isNotEmpty()) append(" ")
                append(
                    "Inbound Tasker events were on before " +
                        "0.98.0 and are removed; Tasker " +
                        "profiles that sent signed events or " +
                        "plugin actions to Frecency no " +
                        "longer reach it.",
                )
            }
        }
        return Row(
            bridge = DikcizBridges.BRIDGE_TASKER,
            title = "Tasker",
            enabled = input.taskerEnabled,
            whatChanged = if (input.taskerEnabled) {
                "On: Muse (with an explicit Tasker grant) can " +
                    "run any named Tasker task, with " +
                    "variables. There is no per-task " +
                    "allowlist; this switch (or the Tasker " +
                    "chrome tile) is the kill switch."
            } else {
                "Off: no Tasker task can run through " +
                    "Frecency and the proxy refuses " +
                    "before any socket, whatever grants exist. " +
                    "This does not close Tasker's 1821 " +
                    "listener: disable the TaskerMCP HTTP " +
                    "profile in Tasker to close the port."
            },
            whereAppears =
                "Nowhere visible — tasks run inside Tasker. " +
                    "Add the Tasker tile from the dock " +
                    "editor for a one-tap switch." +
                    if (legacyNote.isEmpty()) {
                        ""
                    } else {
                        " " + legacyNote
                    } +
                    if (input.taskerLastRun.isEmpty()) {
                        ""
                    } else {
                        " Last run: " + input.taskerLastRun + "."
                    },
            prereqs = listOf(
                enabledPrereq(input.taskerEnabled, "Tasker"),
                Prereq(
                    "Tasker app installed",
                    if (input.taskerInstalled) {
                        PrereqState.Done
                    } else {
                        PrereqState.Missing
                    },
                ),
                Prereq(
                    "Tasker run permission granted to Frecency",
                    if (input.taskerPermissionGranted) {
                        PrereqState.Done
                    } else {
                        PrereqState.Missing
                    },
                ),
                Prereq(
                    "Allow External Access in Tasker " +
                        "(Misc settings)",
                    PrereqState.Unknown,
                    "Frecency cannot read Tasker's setting. If a " +
                        "submitted run does not fire, check that the " +
                        "task exists and this setting is on.",
                ),
                Prereq(
                    "Proxy paired (optional, for tasker " +
                        "list/get/export and gated writes)",
                    if (input.taskerProxyConfigured) {
                        PrereqState.Done
                    } else {
                        PrereqState.Missing
                    },
                    "State: " + input.taskerProxyState + ". " +
                        "Export the vendored TaskerMCP project " +
                        "below, import it in Tasker (replace " +
                        "any existing TaskerMCP project or " +
                        "other 1821 listener; do not " +
                        "duplicate), enable the TaskerMCP " +
                        "HTTP profile, run TaskerMCP.Setup, " +
                        "then pair the token it shows. " +
                        "Pairing rotates it immediately, so " +
                        "the shown/clipboard token dies. " +
                        "Tasker's socket binds all " +
                        "interfaces; the vendored dispatcher " +
                        "refuses non-loopback callers with " +
                        "403. Asset v2 exposes only /import " +
                        "and /config for writes; run/stop/" +
                        "vars/profile/command still answer " +
                        "405. Keep Tasker's Debug " +
                        "To System Log preference off: it " +
                        "logs the token during Setup. Each " +
                        "proxy read makes Tasker write the " +
                        "full configuration to shared " +
                        "storage; Frecency tries to delete " +
                        "that file after reading and says " +
                        "so when it cannot.",
                ),
                Prereq(
                    "Config writes (separate gate, default off)",
                    if (input.taskerWriteEnabled) {
                        PrereqState.Done
                    } else {
                        PrereqState.Missing
                    },
                    if (input.taskerWriteEnabled) {
                        "Write gate ON. taskerPut/Delete may " +
                            "only touch names starting with \"" +
                            input.taskerWritePrefix +
                            "\"; whole-config import needs " +
                            "snapshot-sha confirmation. Every " +
                            "write reports persisted=false: " +
                            "open Tasker and back out of the " +
                            "editor to save, or edits vanish " +
                            "on Tasker restart."
                    } else {
                        "Write gate off: taskerPut/Delete/" +
                            "Import refuse before any socket. " +
                            "Turn it on below only when you " +
                            "want Muse to edit Tasker config " +
                            "(prefix \"" +
                            input.taskerWritePrefix +
                            "\")."
                    },
                ),
            ),
            test = TestPlan(
                action = TestAction.TaskerRun,
                label = "Test: run a named task",
                blockedReason = blocked,
            ),
        )
    }

    private fun museRow(input: Input): Row {
        val blocked = when {
            input.corrupt ->
                "Bridge state is corrupt; reset it below first."
            !input.museEnabled ->
                "Turn the Muse bridge on first."
            !input.museInstalled || !input.museLaunchable ->
                "The Muse app is not installed (or not " +
                    "launchable)."
            else -> null
        }
        return Row(
            bridge = DikcizBridges.BRIDGE_MUSE,
            title = "Muse",
            enabled = input.museEnabled,
            whatChanged = if (input.museEnabled) {
                "On: Frecency can open the Muse app and hand " +
                    "it text (Ask Muse search row, share " +
                    "routing, agent cards). The assistant " +
                    "button works either way."
            } else {
                "Off: Ask Muse, share-to-Muse and card " +
                    "actions are refused. The assistant " +
                    "button is unaffected."
            },
            whereAppears =
                "The Ask Muse row in search, the share sheet " +
                    "destinations, and agent-card actions. " +
                    "No new home-screen tile appears.",
            prereqs = listOf(
                enabledPrereq(input.museEnabled, "Muse"),
                Prereq(
                    "Muse app installed and launchable",
                    if (input.museInstalled && input.museLaunchable) {
                        PrereqState.Done
                    } else {
                        PrereqState.Missing
                    },
                ),
                Prereq(
                    "Muse accepts shared text",
                    if (input.museShareHandler) {
                        PrereqState.Done
                    } else {
                        PrereqState.Unknown
                    },
                    if (input.museShareHandler) {
                        ""
                    } else {
                        "no exported share handler found; " +
                            "text hand-off falls back to " +
                            "just opening Muse"
                    },
                ),
            ),
            test = TestPlan(
                action = TestAction.MuseOpen,
                label = "Test: open Muse",
                blockedReason = blocked,
            ),
        )
    }

    private fun shareRow(input: Input): Row {
        val blocked = when {
            input.corrupt ->
                "Bridge state is corrupt; reset it below first."
            !input.shareEnabled ->
                "Turn the Share bridge on first — until then " +
                    "shares to Frecency are refused."
            else -> null
        }
        return Row(
            bridge = DikcizBridges.BRIDGE_SHARE,
            title = "Share",
            enabled = input.shareEnabled,
            whatChanged = if (input.shareEnabled) {
                "On: Frecency appears in other apps' share " +
                    "sheets, and Muse can send text/files to " +
                    "the destinations below."
            } else {
                "Off: Frecency does not accept shares and " +
                    "share sending is refused."
            },
            whereAppears =
                "Other apps' share sheets (\"Frecency\"), and " +
                    "the share inbox here. Destinations: " +
                    input.shareDestinationLabels
                        .joinToString(", ")
                        .ifEmpty { "(none)" } + ".",
            prereqs = listOf(
                enabledPrereq(input.shareEnabled, "Share"),
                Prereq(
                    "At least one share destination",
                    if (input.shareDestinationLabels.isNotEmpty()) {
                        PrereqState.Done
                    } else {
                        PrereqState.Missing
                    },
                ),
            ),
            test = TestPlan(
                action = TestAction.ShareInbox,
                label = "Test: check share inbox",
                blockedReason = blocked,
            ),
        )
    }

    /** Plain share-inbox state, including the empty state. */
    fun shareInboxText(count: Int): String = when {
        count <= 0 ->
            "Share inbox is empty. Share something to " +
                "Frecency from another app and it will " +
                "appear here."
        count == 1 -> "Share inbox: 1 pending item."
        else -> "Share inbox: $count pending items."
    }

    /** Plain result line for a finished bridge test. */
    fun testResultText(
        action: TestAction,
        result: JSONObject?,
        error: String?,
    ): String {
        if (error != null) return "Test failed: $error"
        return when (action) {
            TestAction.MuseOpen ->
                "Test passed: Muse opened."
            TestAction.TermuxEcho -> {
                val stdout = result?.optString("stdout").orEmpty()
                when {
                    result?.optBoolean("externalAppsDisabled") ==
                        true ->
                        "Test failed: Termux refused external " +
                            "apps. " + TERMUX_EXTERNAL_APPS_ROUTE
                    stdout.contains(TERMUX_ECHO_TEXT) ->
                        "Test passed: Termux ran echo and " +
                            "returned \"$TERMUX_ECHO_TEXT\"."
                    result?.optString("state") == "timeout" ->
                        "Test inconclusive: no result from " +
                            "Termux in time. Check " +
                            "allow-external-apps and that " +
                            "Termux is not waiting on a " +
                            "prompt."
                    else ->
                        "Test finished with state " +
                            (result?.optString("state")
                                ?.ifEmpty { "unknown" } ?: "unknown") +
                            "; echo output was not confirmed."
                }
            }
            TestAction.TaskerRun ->
                "Test sent: Tasker was asked to run \"" +
                    (result?.optString("taskName").orEmpty()) +
                    "\". Tasker does not confirm completion, " +
                    "so check the task's effect in Tasker."
            TestAction.ShareInbox ->
                shareInboxText(result?.optInt("count") ?: 0)
        }
    }
}
