package org.fossify.home.dikciz

import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.fossify.home.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * T6 bridge commands (design §7). Narrow typed commands only —
 * never a generic "send any intent with any extras" widening for
 * scoped tokens. `intentTyped` is the one owner-equivalent typed
 * intent surface: its own explicit grant, no bundle, denied to
 * placed content, URI grants never forwarded.
 *
 * Honest outcomes throughout: submitted ≠ delivered (Tasker),
 * requested ≠ verified (roles), launch fallback is reported as
 * fallback (Muse), Termux results are exactly-once token-bound
 * or the run reports timeout with outcome unknown.
 */
internal object DikcizBridgeCommands {
    private fun text(maximum: Int, description: String? = null): JSONObject =
        JSONObject().put("type", "string").put("maxLength", maximum)
            .apply { description?.let { put("description", it) } }

    private fun integer(minimum: Int, maximum: Int, default: Int? = null): JSONObject =
        JSONObject().put("type", "integer").put("minimum", minimum)
            .put("maximum", maximum)
            .apply { default?.let { put("default", it) } }

    private fun bool(default: Boolean? = null): JSONObject =
        JSONObject().put("type", "boolean")
            .apply { default?.let { put("default", it) } }

    private fun enumeration(vararg values: String): JSONObject =
        text(64).put("enum", JSONArray(values.toList()))

    private fun stringArray(maximumItems: Int, maximumLength: Int): JSONObject =
        JSONObject().put("type", "array").put("maxItems", maximumItems)
            .put("items", text(maximumLength))

    private fun objectField(description: String): JSONObject =
        JSONObject().put("type", "object").put("description", description)

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_GET, "frecency_bridges_get",
            "Read bridge enablement, allowlists, destinations and dormant-holder suspension. " +
                "Owner-only and non-delegable: explicit command.bridgesGet grants are inert. " +
                "Tasker is a general bridge: its section is the gate plus last-run outcome and any " +
                "pre-0.98 migration notice (previously allowlisted task names; inbound removed). Works in safe mode.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_UPDATE, "frecency_bridges_update",
            "Update bridge allowlists/destinations (owner only, sensitive admin). Enabling or disabling a bridge, " +
                "dormant-holder reaffirmation and corrupt-state reset are phone-only enrolment acts " +
                "and are refused for owner tokens and jobs. patch fields: termux{enabled,allowedRoots}, " +
                "tasker{enabled,writeEnabled,writePrefix} " +
                "(writeEnabled/writePrefix are phone-only like " +
                "enablement), muse{enabled,deepLinkTemplate}, " +
                "share{enabled,destinations,autoForwardTextDestinationId}, reaffirmHolders (bridge:holder ids), reset. " +
                "Optional expectedRevision CAS from bridgesGet. Enabling bumps the dormant-grant epoch: pre-existing " +
                "scoped holders are suspended until reaffirmed on the phone.",
            mapOf(
                "patch" to objectField("Bridge patch document; unknown fields are rejected."),
                "expectedRevision" to text(128),
                "fieldClass" to text(16, "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only."),
            ),
            setOf("patch"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TERMUX_STATUS, "frecency_termux_status",
            "Termux bridge posture: installed, version, variant (google_play/run_command/unknown_no_run_command/" +
                "not_installed), runCommandApiAvailable, runCommandServicePresent, plain detail, RUN_COMMAND " +
                "permission granted, bridge enabled, allowed roots, recent run registry (metadata only). The Google " +
                "Play Termux build has no RUN_COMMAND API at all (nothing to grant); only F-Droid/GitHub Termux " +
                "defines it. allow-external-apps is unverifiable before a run and is reported as such. " +
                "Explicit command.termuxStatus grant only; no bundle.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TERMUX_RUN, "frecency_termux_run",
            "Run an argv-only command in Termux via the RUN_COMMAND intent. This is arbitrary code execution as the Termux " +
                "user: explicit command.termuxRun grant only, no bundle, denied to widgets. path must be absolute under an allowlisted root (default Termux home/prefix); no shell form, " +
                "no environment map, workdir under allowlisted roots. Requires the bridge enabled on the phone, the " +
                "com.termux.permission.RUN_COMMAND permission granted, and Termux allow-external-apps=true. The Google " +
                "Play Termux build lacks the RUN_COMMAND API entirely and fails bridge_target_unavailable before any " +
                "permission check; install F-Droid/GitHub Termux for this bridge. Results return " +
                "through a token-bound exactly-once PendingIntent; timeout reports outcome unknown, never success.",
            mapOf(
                "path" to text(1024, "Absolute executable/script path under an allowlisted root."),
                "args" to stringArray(64, 4096),
                "workdir" to text(1024),
                "background" to bool(true),
                "sessionAction" to enumeration(
                    "switchToNewSessionAndOpenActivity",
                    "keepCurrentSessionAndOpenActivity",
                    "switchToNewSessionAndDontOpenActivity",
                    "keepCurrentSessionAndDontOpenActivity",
                ),
                "timeoutMilliseconds" to integer(1000, 120_000, 30_000),
                "waitForResult" to bool(true),
            ),
            setOf("path"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_RUN, "frecency_tasker_run",
            "Run any named Tasker task via Tasker's external-access broadcast (general bridge, 0.98.0: " +
                "no per-task allowlist). Tasker tasks are arbitrary automation: explicit command.taskerRun " +
                "grant only, no bundle, and the phone-only Tasker gate (Bridges settings or the Tasker " +
                "chrome switch) must be on. Variables are bounded lowercase local variables with " +
                "string/number/boolean values, sent as Tasker %name values; parameters map to %par1..%par8. " +
                "The broadcast action is always net.dinglisch.android.tasker.ACTION_TASK, also for the " +
                "market package net.dinglisch.android.taskerm. A receiver is verified before sending: with " +
                "none the call fails tasker_no_receiver and nothing is sent. " +
                "Outcome is submitted, never delivered or completed: Tasker completion broadcasts are " +
                "unauthenticated and are not trusted. Audit records the task name and variable names, never values.",
            mapOf(
                "taskName" to text(128),
                "variables" to objectField(
                    "Lowercase local variable name to string, number or boolean value, at most 16.",
                ),
                "parameters" to stringArray(8, 1024),
                "priority" to integer(0, 10),
            ),
            setOf("taskName"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_STATUS, "frecency_tasker_status",
            "Tasker bridge posture, read-only: installed, package, version, run-tasks permission granted, " +
                "phone-only gate enabled, externalAccess (always unknown: Tasker's Allow External Access " +
                "setting cannot be read and is never probed with a real task), proxy state " +
                "(not_configured/down/up/unauthorized, cached authenticated ping to 127.0.0.1:1821, " +
                "project version vs the vendored asset), config-write posture (separate phone-only " +
                "write gate default off, write-allow prefix, last write with persisted=false), " +
                "inbound (removed in 0.98.0) and the last run outcome " +
                "(task and variable names only). Callable with the gate off so the gate state itself is " +
                "reportable. Explicit command.taskerStatus grant only; no bundle.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_LIST, "frecency_tasker_list",
            "List Tasker projects/profiles/tasks/scenes (kind, id, name) and global variable names " +
                "(names only, never values) via the vendored proxy on 127.0.0.1:1821. Global names come " +
                "from the proxy's varlist route (globalsSource=varlist). When that read fails, the rest " +
                "of the list is still returned with globalsSource=unavailable and an error code: the " +
                "empty globals array is then not evidence that no globals exist. " +
                "Requires the phone-only Tasker gate on and a paired proxy token; gate off refuses " +
                "before any socket. Explicit command.taskerList grant only; no bundle. Each read makes " +
                "Tasker write its full configuration to shared storage " +
                "(/sdcard/Tasker/configs/user/tasker-mcp-live.xml); Frecency attempts to delete it " +
                "after reading and reports sharedBackupFile honestly.",
            mapOf(
                "kind" to enumeration(
                    "project", "profile", "task", "scene",
                ),
            ),
            readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_GET, "frecency_tasker_get",
            "Read one Tasker entity (project/profile/task/scene by exact name or id) as XML via the " +
                "vendored proxy, size-capped inline (default 256 KiB, max 1 MiB; over-cap " +
                "returns summary only, use taskerExport). The proxy token is redacted from returned " +
                "XML. Requires the phone-only Tasker gate on and a paired token. Explicit " +
                "command.taskerGet grant only; no bundle. Shared-storage backup file handling as in " +
                "taskerList.",
            mapOf(
                "kind" to enumeration(
                    "project", "profile", "task", "scene",
                ),
                "entityName" to text(256),
                "entityId" to text(32),
                "includeXml" to bool(true),
                "maxXmlBytes" to integer(1024, 1_048_576, 262_144),
            ),
            setOf("kind"), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_EXPORT, "frecency_tasker_export",
            "Snapshot the full Tasker configuration (token redacted) to a private Frecency file via " +
                "the vendored proxy; returns path, sha256, byte count and entity counts, " +
                "never inline XML. Keeps the last 10 exports. Requires the phone-only Tasker gate on " +
                "and a paired token. Explicit command.taskerExport grant only; no bundle. " +
                "Shared-storage backup file handling as in taskerList.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_PUT, "frecency_tasker_put",
            "Create or replace one Tasker task/profile (entity XML, optionally wrapped in a " +
                "single-entity TaskerData export) via the vendored proxy. The entity name must carry " +
                "the phone-configured write-allow prefix (default MCP_; empty prefix disables writes). " +
                "Requires the Tasker gate on, the separate phone-only write gate on (default off), a " +
                "paired token and the explicit command.taskerPut grant (no bundle). A snapshot of the " +
                "current config is kept before writing; the fresh-vs-proposed diff must touch only the " +
                "target (plus project membership) or the write refuses. dryRun returns the diff without " +
                "applying. Result always carries persisted=false: edits live in Tasker's running copy " +
                "and vanish on Tasker restart unless saved in the Tasker editor. Tasks apply via " +
                "Import Data in place by name (Tasker's own refusal surfaces as tasker_import_failed); " +
                "profiles apply as a whole-config import. Verified by re-reading the config after " +
                "applying; applied_unverified is reported honestly with verifyDetail naming whether " +
                "readbacks showed the change, never as success.",
            mapOf(
                "kind" to text(16, "task or profile."),
                "xml" to text(1_048_576, "Single Task/Profile entity XML."),
                "dryRun" to bool(false),
            ),
            setOf("kind", "xml"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_DELETE, "frecency_tasker_delete",
            "Delete one prefix-named Tasker task/profile via the vendored proxy. Same gates and " +
                "explicit command.taskerDelete grant as taskerPut. Snapshot-before-delete and " +
                "diff checks apply; deleting a task that a profile references as entry/exit refuses " +
                "rather than leaving a dangling reference. dryRun returns the diff without applying. " +
                "persisted=false always (see taskerPut).",
            mapOf(
                "kind" to text(16, "task or profile."),
                "entityName" to text(256),
                "dryRun" to bool(false),
            ),
            setOf("kind", "entityName"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_TASKER_IMPORT, "frecency_tasker_import",
            "Replace the whole Tasker configuration with the supplied TaskerData XML. Destructive " +
                "beyond the write prefix by design: requires the Tasker gate, the separate phone-only " +
                "write gate (default off), a paired token and the explicit command.taskerImport grant " +
                "(no bundle). A snapshot of the current config is always taken first and kept; " +
                "dryRun=true returns the added/changed/removed diff plus the snapshot sha256, and a " +
                "real import requires confirmSnapshotSha256 equal to the fresh pre-import snapshot " +
                "sha, so a config that changed since review refuses. Anonymous tasks/profiles/scenes " +
                "and duplicate names/ids refuse. The proxy token global is preserved across the " +
                "import. persisted=false always (see taskerPut); verified by re-reading after applying.",
            mapOf(
                "xml" to text(4_194_304, "Whole TaskerData configuration XML."),
                "confirmSnapshotSha256" to text(64),
                "dryRun" to bool(false),
            ),
            setOf("xml"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizTaskerPersist.TYPE, DikcizTaskerPersist.TOOL,
            "Assisted Tasker persist: make Tasker save its running configuration (taskerPut/Delete/Import " +
                "report persisted=false) by visibly opening the Tasker editor and Backing out of it. " +
                "Requires the Tasker bridge gate, the separate phone-only write gate, the accessibility " +
                "second gate with a connected accessibility service, and an unlocked interactive device; " +
                "dryRun=true reports those preconditions only. Remote callers first call without confirmId " +
                "to create an owner-visible phone confirmation (outcome confirmation_required), the owner " +
                "approves on the phone, then the caller repeats with confirmId within 120 seconds of " +
                "approval; a direct owner-UI call needs no confirmation. At most two Back presses, " +
                "stopping as soon as the observed foreground leaves Tasker; an unexpected dialog aborts " +
                "with blocked_by_dialog and nothing is clicked. Success is outcome persist_completed " +
                "with persisted=unverified_editor_exit and verifiedBackExit=true: the editor exit is " +
                "observed, Tasker's own write is not independently verified. Explicit " +
                "command.taskerPersist grant only, no bundle; cannot run inside jobStart, sequence or batch.",
            mapOf(
                DikcizTaskerPersist.KEY_CONFIRM_ID to text(
                    64,
                    "Confirmation id from the confirmation_required phase; omit on the first remote call.",
                ),
                DikcizTaskerPersist.KEY_DRY_RUN to bool(false),
                DikcizTaskerPersist.KEY_TIMEOUT_MILLISECONDS to integer(
                    DikcizTaskerPersist.MINIMUM_TIMEOUT_MILLISECONDS,
                    DikcizTaskerPersist.MAXIMUM_TIMEOUT_MILLISECONDS,
                    DikcizTaskerPersist.DEFAULT_TIMEOUT_MILLISECONDS,
                ),
            ),
            readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_MUSE_STATUS, "frecency_muse_status",
            "Muse app presence as verified at runtime: installed, version, launchable, exported SEND/PROCESS_TEXT/VIEW handlers " +
                "in the Muse package, bridge enabled, the assistant choice from launcher.assistant (assistantComponent, " +
                "assistantMode), whether an owner-configured chat deep-link template is set, " +
                "dictation recognizer availability and Ask-Muse notification state. No Muse API or deep-link scheme " +
                "is assumed or invented: deep links use only the owner's template, resolved package-pinned. " +
                "Explicit command.museStatus grant only.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_MUSE_OPEN, "frecency_muse_open",
            "Open Muse: launch; shareText/processText send text to the assistant chosen on the phone " +
                "(launcher.assistant component), else to Muse's exported handlers, else to a system chooser when Muse " +
                "is absent; deepLink expands the owner-configured template (bridgesUpdate muse{deepLinkTemplate}) with " +
                "chatId/text and resolves it package-pinned to the chosen assistant package, else Muse only; dictate " +
                "starts the system speech recognizer and hands the transcript to " +
                "Muse; askNotification posts Frecency's Ask-Muse notification (type/dictate/open actions). Every " +
                "unavailable surface falls back to a plain launch or reports why, never a claimed success. Requires " +
                "the Muse bridge enabled on the phone. Explicit command.museOpen grant only.",
            mapOf(
                "action" to enumeration(
                    "launch", "shareText", "processText",
                    "deepLink", "dictate", "askNotification",
                ),
                "text" to text(8192),
                "chatId" to text(128),
            ),
            setOf("action"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_ROLES_LIST, "frecency_roles_list",
            "RoleManager roles relevant to a launcher (home, sms, browser, dialer, assistant) with current holder package, " +
                "whether Frecency holds/is eligible, and honest unknown where Android restricts holder reads. " +
                "Explicit command.rolesList grant or apps.read.v4.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_ROLE_REQUEST, "frecency_role_request",
            "Request the HOME role through the system dialog (owner confirms on the phone; result is requested, then " +
                "verified by re-reading the holder). Only HOME is requestable by Frecency; assistant/sms/browser/dialer " +
                "require component sets Frecency does not declare and must not declare merely to request roles, so those " +
                "open the default-apps Settings screen and report settings_opened. Explicit command.roleRequest grant only.",
            mapOf(
                "role" to enumeration("home", "sms", "browser", "dialer", "assistant"),
            ),
            setOf("role"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_APP_SHORTCUTS, "frecency_app_shortcuts",
            "Launcher shortcut catalogue via LauncherApps. Requires Frecency to be the default launcher " +
                "(shortcut-host permission); when not held the blocker is reported and no partial data returns. " +
                "Hidden apps are excluded without hidden authority. Labels are app-supplied text, bounded, never markup. " +
                "Optional userSerial selects a work profile (0/absent = personal; app keys serialize bare pkg/cls, work as pkg/cls#u<serial>). " +
                "Explicit command.appShortcuts grant or apps.read.v4.",
            mapOf(
                "packageName" to text(255),
                "userSerial" to integer(0, 1000000, 0),
                "query" to text(128),
                "limit" to integer(
                    1, DikcizNativeCommands.MAXIMUM_LIMIT,
                    DikcizNativeCommands.DEFAULT_LIMIT,
                ),
                "offset" to integer(0, DikcizNativeCommands.MAXIMUM_OFFSET, 0),
            ),
            readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_SHORTCUT_LAUNCH, "frecency_shortcut_launch",
            "Launch one app shortcut via LauncherApps.startShortcut, re-checking shortcut-host permission and hidden " +
                "authority at launch time. Explicit command.shortcutLaunch grant or apps.launch.v2.",
            mapOf(
                "packageName" to text(255),
                "shortcutId" to text(256),
                "userSerial" to integer(0, 1000000, 0),
            ),
            setOf("packageName", "shortcutId"), readOnly = false, mainThread = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_SHORTCUT_PIN, "frecency_shortcut_pin",
            "Pin or unpin one app shortcut for this launcher via LauncherApps.pinShortcuts (shortcut-host permission " +
                "required). Pinned state is Android state; the catalogue reports it. placeTile=true (with pinned=true) " +
                "also places a pinned-shortcut home tile on the selected page (deduped; first free cell) that launches " +
                "the shortcut, falling back to the app with a toast if it disappears. Explicit command.shortcutPin grant only.",
            mapOf(
                "packageName" to text(255),
                "shortcutId" to text(256),
                "userSerial" to integer(0, 1000000, 0),
                "pinned" to bool(true),
                "placeTile" to bool(false),
            ),
            setOf("packageName", "shortcutId"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_OWN_SHORTCUTS_PUBLISH, "frecency_own_shortcuts_publish",
            "Publish Frecency's own dynamic shortcuts (closed kinds: home, drawer, askMuse, askMuseVoice, askMuseType, shareInbox, bridges) or clear " +
                "them with an empty list. Owner-only and non-delegable. Shortcut intents carry only the closed kind; no " +
                "caller text or arbitrary component can ride a published shortcut.",
            mapOf(
                "shortcuts" to JSONObject().put("type", "array").put("maxItems", 8)
                    .put(
                        "items",
                        JSONObject().put("type", "object")
                            .put(
                                "properties",
                                JSONObject()
                                    .put("id", text(64))
                                    .put(
                                        "kind",
                                        enumeration(
                                            "home", "drawer", "askMuse",
                                            "askMuseVoice", "askMuseType",
                                            "shareInbox", "bridges",
                                        ),
                                    )
                                    .put("label", text(48)),
                            )
                            .put(
                                "required",
                                JSONArray(listOf("id", "kind", "label")),
                            )
                            .put("additionalProperties", false),
                    ),
            ),
            setOf("shortcuts"), readOnly = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_SHARE_SEND, "frecency_share_send",
            "Send text and/or files through ACTION_SEND/SEND_MULTIPLE to an allowlisted destination, the system chooser, " +
                "or (owner only) an explicit package/component. Scoped callers must use a destinationId from the private " +
                "allowlist or the chooser; explicit targets are owner-only, so a scoped grant cannot exfiltrate to an " +
                "arbitrary app. URIs must be content:// or a /sdcard path; files are copied to Frecency's own outbox and " +
                "re-shared under its FileProvider with a read grant — private filesDir paths are refused and sender grants " +
                "are never forwarded. Requires the share bridge enabled. Explicit command.shareSend grant only.",
            mapOf(
                "text" to text(16384),
                "subject" to text(512),
                "uris" to stringArray(8, 2048),
                "mimeType" to text(128),
                "destinationId" to text(64),
                "targetPackage" to text(255),
                "targetComponent" to text(512),
                "chooserTitle" to text(120),
            ),
            // Copying streams to the outbox must not block the
            // main thread; only the final startActivity hops back.
            readOnly = false, mainThread = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_SHARE_INBOX_LIST, "frecency_share_inbox_list",
            "List pending received shares (owner-only): metadata, text digest and, for the owner, bounded text. " +
                "Streams stay in private storage until forwarded or discarded; expiry is 24 h.",
            emptyMap(), readOnly = true,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_SHARE_INBOX_MANAGE, "frecency_share_inbox_manage",
            "Forward a received share to an allowlisted destination, save it as a searchable note, or discard it " +
                "(owner-only). Forwarding re-shares Frecency's own copy; the sender's URI grant is never forwarded. " +
                "Streams are never auto-forwarded.",
            mapOf(
                "id" to text(64),
                "action" to enumeration("forward", "discard", "saveNote"),
                "destinationId" to text(64),
            ),
            setOf("id", "action"), readOnly = false, mainThread = false,
        ),
        DikcizNativeCommands.Definition(
            DikcizBridges.TYPE_INTENT_TYPED, "frecency_intent_typed",
            "Send one explicit-component intent with typed extras (string/number/boolean/string-array, bounded). " +
                "Owner-equivalent power: explicit command.intentTyped grant only, no bundle, denied to placed content; " +
                "existing command.intent holders gain nothing. Flags are a closed allowlist (newTask, clearTop, singleTop); " +
                "URI permission grants are never forwarded; components in Frecency's own package are refused; the target " +
                "component must be exported.",
            mapOf(
                "kind" to enumeration("activity", "broadcast"),
                "component" to text(512),
                "action" to text(256),
                "dataUri" to text(2048),
                "mimeType" to text(128),
                "extras" to objectField(
                    "At most 16 typed extras: string (<=4096), number, boolean, or string array (<=16 x 512).",
                ),
                "flags" to stringArray(3, 32),
            ),
            setOf("kind", "component", "action"), readOnly = false, mainThread = true,
        ),
    )

    fun validate(type: String, request: JSONObject) {
        when (type) {
            DikcizTaskerPersist.TYPE ->
                DikcizTaskerPersist.validate(request)
            DikcizBridges.TYPE_TERMUX_RUN -> validateTermuxRun(request)
            DikcizBridges.TYPE_TASKER_RUN -> validateTaskerRun(request)
            DikcizBridges.TYPE_TASKER_GET -> {
                val name = request.optString("entityName")
                val id = request.optString("entityId")
                if ((name.isEmpty()) == (id.isEmpty())) {
                    DikcizNativeCommands.invalid(
                        "exactly one of entityName and entityId " +
                            "is required",
                    )
                }
                if (name.any { it.isISOControl() } ||
                    id.any { !it.isDigit() }
                ) {
                    DikcizNativeCommands.invalid(
                        "entityName/entityId is invalid",
                    )
                }
            }
            DikcizBridges.TYPE_TASKER_PUT,
            DikcizBridges.TYPE_TASKER_DELETE -> {
                if (request.optString("kind") !in
                    setOf("task", "profile")
                ) {
                    DikcizNativeCommands.invalid(
                        "kind must be task or profile",
                    )
                }
            }
            DikcizBridges.TYPE_TASKER_IMPORT -> {
                val confirm =
                    request.optString("confirmSnapshotSha256")
                if (confirm.isNotEmpty() &&
                    !Regex("[0-9a-fA-F]{64}").matches(confirm)
                ) {
                    DikcizNativeCommands.invalid(
                        "confirmSnapshotSha256 must be 64 hex",
                    )
                }
                if (!request.optBoolean("dryRun", false) &&
                    confirm.isEmpty()
                ) {
                    DikcizNativeCommands.invalid(
                        "taskerImport requires dryRun=true " +
                            "first, then confirmSnapshotSha256",
                    )
                }
            }
            DikcizBridges.TYPE_MUSE_OPEN -> {
                val action = request.getString("action")
                val textValue = request.optString("text")
                val chatId = request.optString("chatId")
                when (action) {
                    "shareText", "processText" -> {
                        if (textValue.isEmpty()) {
                            DikcizNativeCommands.invalid(
                                "$action requires text",
                            )
                        }
                        if (chatId.isNotEmpty()) {
                            DikcizNativeCommands.invalid(
                                "chatId applies to deepLink only",
                            )
                        }
                    }
                    "deepLink" -> {
                        if (chatId.isEmpty() && textValue.isEmpty()) {
                            DikcizNativeCommands.invalid(
                                "deepLink requires chatId and/or text",
                            )
                        }
                        if (chatId.isNotEmpty()) {
                            DikcizMuseIntegration.chatIdError(chatId)
                                ?.let {
                                    DikcizNativeCommands.invalid(it)
                                }
                        }
                    }
                    "launch", "dictate", "askNotification" -> {
                        if (textValue.isNotEmpty() ||
                            chatId.isNotEmpty()
                        ) {
                            DikcizNativeCommands.invalid(
                                "$action does not accept text/chatId",
                            )
                        }
                    }
                    else -> DikcizNativeCommands.invalid(
                        "unknown museOpen action",
                    )
                }
            }
            DikcizBridges.TYPE_APP_SHORTCUTS ->
                request.optString("packageName").takeIf { it.isNotEmpty() }?.let {
                    if (!DikcizBridges.isPackageName(it)) {
                        DikcizNativeCommands.invalid("packageName is invalid")
                    }
                }
            DikcizBridges.TYPE_SHORTCUT_LAUNCH, DikcizBridges.TYPE_SHORTCUT_PIN -> {
                if (!DikcizBridges.isPackageName(request.getString("packageName"))) {
                    DikcizNativeCommands.invalid("packageName is invalid")
                }
                if (request.getString("shortcutId").any { it.isISOControl() }) {
                    DikcizNativeCommands.invalid("shortcutId is invalid")
                }
            }
            DikcizBridges.TYPE_OWN_SHORTCUTS_PUBLISH ->
                validateOwnShortcuts(request)
            DikcizBridges.TYPE_SHARE_SEND -> validateShareSend(request)
            DikcizBridges.TYPE_INTENT_TYPED -> validateIntentTyped(request)
            DikcizBridges.TYPE_UPDATE -> validateBridgesUpdate(request)
        }
    }

    internal fun validateTermuxRun(request: JSONObject) {
        val path = request.getString("path")
        if (DikcizBridges.normalizeAbsolutePath(path) == null) {
            DikcizNativeCommands.invalid(
                "path must be absolute with no .. segments",
            )
        }
        request.optString("workdir").takeIf { it.isNotEmpty() }?.let {
            if (DikcizBridges.normalizeAbsolutePath(it) == null) {
                DikcizNativeCommands.invalid("workdir must be absolute with no .. segments")
            }
        }
        val args = request.optJSONArray("args")
        if (args != null) {
            for (index in 0 until args.length()) {
                val arg = args.opt(index) as? String
                    ?: DikcizNativeCommands.invalid("args must be strings")
                if (arg.any { it.isISOControl() && it != '\t' }) {
                    DikcizNativeCommands.invalid("args contain control characters")
                }
            }
        }
    }

    internal fun validateTaskerRun(request: JSONObject) {
        val taskName = request.getString("taskName")
        if (taskName.isBlank() || taskName.any { it.isISOControl() }) {
            DikcizNativeCommands.invalid("taskName is invalid")
        }
        val variables = request.optJSONObject("variables")
        if (variables != null) {
            if (variables.length() > 16) {
                DikcizNativeCommands.invalid("at most 16 variables")
            }
            variables.keys().forEach { name ->
                if (!DikcizBridges.validVariableName(name)) {
                    DikcizNativeCommands.invalid(
                        "variable names must be lowercase [a-z][a-z0-9_]{0,31}",
                    )
                }
                when (val value = variables.opt(name)) {
                    is String -> if (value.length > 4096) {
                        DikcizNativeCommands.invalid("variable value too large")
                    }
                    is Boolean -> Unit
                    is Number -> if (!value.toDouble().isFinite()) {
                        DikcizNativeCommands.invalid(
                            "variable values must be finite numbers",
                        )
                    }
                    else -> DikcizNativeCommands.invalid(
                        "variable values must be strings, numbers or booleans",
                    )
                }
            }
        }
    }

    internal fun validateOwnShortcuts(request: JSONObject) {
        val shortcuts = request.getJSONArray("shortcuts")
        val ids = mutableSetOf<String>()
        for (index in 0 until shortcuts.length()) {
            val shortcut = shortcuts.getJSONObject(index)
            val id = shortcut.getString("id")
            if (!Regex("[A-Za-z][A-Za-z0-9_-]{0,63}").matches(id) || !ids.add(id)) {
                DikcizNativeCommands.invalid("shortcut id invalid or duplicated")
            }
            if (shortcut.getString("kind") !in DikcizBridges.OWN_SHORTCUT_KINDS) {
                DikcizNativeCommands.invalid("shortcut kind is not allowlisted")
            }
            val label = shortcut.getString("label")
            if (label.isBlank() || label.any { it.isISOControl() }) {
                DikcizNativeCommands.invalid("shortcut label is invalid")
            }
        }
    }

    internal fun validateShareSend(request: JSONObject) {
        val text = request.optString("text")
        val uris = request.optJSONArray("uris")
        if (text.isEmpty() && (uris == null || uris.length() == 0)) {
            DikcizNativeCommands.invalid("shareSend requires text or uris")
        }
        val targets = listOf("destinationId", "targetPackage", "targetComponent")
            .count { request.optString(it).isNotEmpty() }
        if (targets > 1) {
            DikcizNativeCommands.invalid(
                "at most one of destinationId, targetPackage, targetComponent",
            )
        }
        request.optString("targetPackage").takeIf { it.isNotEmpty() }?.let {
            if (!DikcizBridges.isPackageName(it)) {
                DikcizNativeCommands.invalid("targetPackage is invalid")
            }
        }
        request.optString("targetComponent").takeIf { it.isNotEmpty() }?.let {
            if (DikcizBridges.parseComponent(it) == null) {
                DikcizNativeCommands.invalid("targetComponent is invalid")
            }
        }
        if (uris != null) {
            for (index in 0 until uris.length()) {
                val uri = uris.opt(index) as? String
                    ?: DikcizNativeCommands.invalid("uris must be strings")
                validateShareUri(uri)
            }
        }
        request.optString("mimeType").takeIf { it.isNotEmpty() }?.let {
            if (!DikcizShareInbox.mimeAllowed(it) && it != "*/*") {
                DikcizNativeCommands.invalid("mimeType is not allowlisted")
            }
        }
    }

    internal fun validateShareUri(uri: String) {
        when {
            uri.startsWith("content://", ignoreCase = true) -> {
                val authority = DikcizBridges.contentAuthority(uri)
                if (authority.isNullOrEmpty()) {
                    DikcizNativeCommands.invalid("content URI requires an authority")
                }
                // B1: never read Frecency's own providers back
                // through shareSend (share inbox/outbox exfil).
                // isOwnAuthority takes the host after the last
                // '@' and percent-decodes first, so userinfo or
                // %40 spellings cannot hide our provider.
                if (DikcizBridges.isOwnAuthority(authority)) {
                    DikcizNativeCommands.invalid(
                        "content URIs from Frecency's own providers are refused",
                    )
                }
            }
            uri.startsWith("/sdcard/") || uri.startsWith("/storage/emulated/0/") -> {
                if (DikcizBridges.normalizeAbsolutePath(uri) == null) {
                    DikcizNativeCommands.invalid("file path is invalid")
                }
            }
            else -> DikcizNativeCommands.invalid(
                "uris must be content:// or a /sdcard path; " +
                    "private and other-scheme URIs are refused",
            )
        }
    }

    internal fun validateIntentTyped(request: JSONObject) {
        val component = DikcizBridges.parseComponent(
            request.getString("component"),
        ) ?: DikcizNativeCommands.invalid("component is invalid")
        val action = request.getString("action")
        if (!Regex("[A-Za-z][A-Za-z0-9_.]{0,255}").matches(action)) {
            DikcizNativeCommands.invalid("action is invalid")
        }
        request.optString("dataUri").takeIf { it.isNotEmpty() }?.let { data ->
            val scheme = data.substringBefore(':', "").lowercase()
            if (scheme !in setOf("https", "http", "geo", "market", "tel", "mailto", "sms", "smsto")) {
                DikcizNativeCommands.invalid(
                    "dataUri scheme is not allowlisted; content/file grants are never forwarded",
                )
            }
        }
        val flags = request.optJSONArray("flags")
        if (flags != null) {
            for (index in 0 until flags.length()) {
                if (flags.optString(index) !in setOf("newTask", "clearTop", "singleTop")) {
                    DikcizNativeCommands.invalid("flags must be newTask, clearTop or singleTop")
                }
            }
        }
        val extras = request.optJSONObject("extras")
        if (extras != null) {
            if (extras.length() > 16) {
                DikcizNativeCommands.invalid("at most 16 extras")
            }
            extras.keys().forEach { key ->
                if (!Regex("[A-Za-z][A-Za-z0-9_.]{0,127}").matches(key)) {
                    DikcizNativeCommands.invalid("extra key is invalid: $key")
                }
                when (val value = extras.opt(key)) {
                    is String -> if (value.length > 4096) {
                        DikcizNativeCommands.invalid("extra $key too large")
                    }
                    is Boolean -> Unit
                    is Number -> if (!value.toDouble().isFinite()) {
                        DikcizNativeCommands.invalid("extra $key must be finite")
                    }
                    is JSONArray -> {
                        if (value.length() > 16) {
                            DikcizNativeCommands.invalid("extra $key array too large")
                        }
                        for (index in 0 until value.length()) {
                            val item = value.opt(index) as? String
                                ?: DikcizNativeCommands.invalid(
                                    "extra $key must be a string array",
                                )
                            if (item.length > 512) {
                                DikcizNativeCommands.invalid("extra $key item too large")
                            }
                        }
                    }
                    else -> DikcizNativeCommands.invalid(
                        "extra $key must be string, number, boolean or string array",
                    )
                }
            }
        }
        if (component.first.isEmpty()) {
            DikcizNativeCommands.invalid("component package is empty")
        }
    }

    internal fun validateBridgesUpdate(request: JSONObject) {
        val patch = request.getJSONObject("patch")
        val allowed = setOf(
            "termux", "tasker", "muse", "share",
            "reaffirmHolders", "reset",
        )
        val unknown = patch.keys().asSequence().toSet() - allowed
        if (unknown.isNotEmpty()) {
            DikcizNativeCommands.invalid(
                "patch has unknown fields: ${unknown.sorted()}",
            )
        }
        if (patch.length() == 0) {
            DikcizNativeCommands.invalid("patch must change at least one field")
        }
    }

    fun execute(
        context: Context,
        type: String,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizPowerMode.requireAllows(type)
        DikcizBridges.attach(context)
        DikcizTaskerProxy.attach(context)
        return when (type) {
            DikcizBridges.TYPE_GET -> bridgesGet(context)
            DikcizBridges.TYPE_UPDATE -> bridgesUpdate(context, request, actor)
            DikcizBridges.TYPE_TERMUX_STATUS -> termuxStatus(context, actor)
            DikcizBridges.TYPE_TERMUX_RUN -> termuxRun(context, request, actor)
            DikcizBridges.TYPE_TASKER_RUN -> taskerRun(context, request, actor)
            DikcizBridges.TYPE_TASKER_STATUS -> taskerStatus(context)
            DikcizBridges.TYPE_TASKER_LIST ->
                taskerProxyRead(context, actor) {
                    DikcizTaskerProxy.list(
                        request.optString("kind")
                            .ifEmpty { null },
                    )
                }
            DikcizBridges.TYPE_TASKER_GET ->
                taskerProxyRead(context, actor) {
                    DikcizTaskerProxy.get(
                        kind = request.getString("kind"),
                        name = request.optString("entityName")
                            .ifEmpty { null },
                        id = request.optString("entityId")
                            .ifEmpty { null },
                        includeXml = request.optBoolean(
                            "includeXml", true,
                        ),
                        maxXmlBytes = request.optInt(
                            "maxXmlBytes", 262_144,
                        ),
                    )
                }
            DikcizBridges.TYPE_TASKER_EXPORT ->
                taskerProxyRead(context, actor) {
                    DikcizTaskerProxy.export()
                }
            DikcizBridges.TYPE_TASKER_PUT ->
                taskerProxyWrite(context, actor) {
                    DikcizTaskerProxy.put(
                        kind = request.getString("kind"),
                        xml = request.getString("xml"),
                        prefix =
                            DikcizBridges.state()
                                .taskerWritePrefix,
                        dryRun = request.optBoolean(
                            "dryRun", false,
                        ),
                    )
                }
            DikcizBridges.TYPE_TASKER_DELETE ->
                taskerProxyWrite(context, actor) {
                    DikcizTaskerProxy.delete(
                        kind = request.getString("kind"),
                        name = request.getString("entityName"),
                        prefix =
                            DikcizBridges.state()
                                .taskerWritePrefix,
                        dryRun = request.optBoolean(
                            "dryRun", false,
                        ),
                    )
                }
            DikcizBridges.TYPE_TASKER_IMPORT ->
                taskerProxyWrite(context, actor) {
                    DikcizTaskerProxy.import(
                        xml = request.getString("xml"),
                        confirmSnapshotSha256 = request
                            .optString("confirmSnapshotSha256")
                            .ifEmpty { null },
                        dryRun = request.optBoolean(
                            "dryRun", false,
                        ),
                    )
                }
            DikcizTaskerPersist.TYPE ->
                DikcizTaskerPersist.execute(context, request, actor)
            DikcizBridges.TYPE_MUSE_STATUS -> museStatus(context, actor)
            DikcizBridges.TYPE_MUSE_OPEN -> museOpen(context, request, actor)
            DikcizBridges.TYPE_ROLES_LIST -> rolesList(context)
            DikcizBridges.TYPE_ROLE_REQUEST -> roleRequest(context, request)
            DikcizBridges.TYPE_APP_SHORTCUTS -> appShortcuts(context, request, actor)
            DikcizBridges.TYPE_SHORTCUT_LAUNCH ->
                shortcutLaunch(context, request, actor)
            DikcizBridges.TYPE_SHORTCUT_PIN -> shortcutPin(context, request, actor)
            DikcizBridges.TYPE_OWN_SHORTCUTS_PUBLISH ->
                ownShortcutsPublish(context, request)
            DikcizBridges.TYPE_SHARE_SEND -> shareSend(context, request, actor)
            DikcizBridges.TYPE_SHARE_INBOX_LIST -> shareInboxList(context)
            DikcizBridges.TYPE_SHARE_INBOX_MANAGE ->
                shareInboxManage(context, request, actor)
            DikcizBridges.TYPE_INTENT_TYPED -> intentTyped(context, request)
            else -> DikcizNativeCommands.invalid()
        }
    }

    // ---- bridges admin ---------------------------------------------

    private fun bridgeJson(
        context: Context,
        name: String,
        state: DikcizBridges.State,
    ): JSONObject {
        val bridge = state.bridge(name)
        return JSONObject()
            .put("enabled", bridge.enabled)
            .put("epoch", bridge.epoch)
            .put("reaffirmedHolders", JSONArray(bridge.reaffirmedHolders.sorted()))
            .put(
                "suspendedHolders",
                JSONArray(suspendedHolders(context, name, state)),
            )
    }

    /**
     * Holders suspended by the dormant-grant epoch: scoped tokens
     * created before enablement holding the bridge grant. Best
     * effort enumeration for the owner's review; the handler gate
     * is authoritative per call.
     */
    internal fun suspendedHolders(
        context: Context,
        bridge: String,
        state: DikcizBridges.State,
    ): List<String> {
        val bridgeState = state.bridge(bridge)
        if (!bridgeState.enabled) return emptyList()
        val grants = when (bridge) {
            DikcizBridges.BRIDGE_TERMUX -> setOf("command.termuxRun")
            DikcizBridges.BRIDGE_TASKER -> setOf(
                "command.taskerRun", "command.taskerStatus",
                "command.taskerList", "command.taskerGet",
                "command.taskerExport", "command.taskerPut",
                "command.taskerDelete", "command.taskerImport",
                "command.taskerPersist",
            )
            DikcizBridges.BRIDGE_MUSE -> setOf("command.museOpen")
            else -> setOf("command.shareSend")
        }
        return DikcizDormancy.suspendedHolderIds(
            DikcizRemoteAccessAuth.holdersOf(context, grants)
                .map { holder ->
                    DikcizDormancy.HolderRef(
                        holder.id, holder.createdAt,
                        holder.ancestors.map {
                            it.id to it.createdAt
                        },
                    )
                },
            bridgeState.epoch, bridgeState.reaffirmedHolders,
        )
    }

    private fun bridgesGet(context: Context): JSONObject {
        val state = DikcizBridges.state()
        return JSONObject()
            .put("revision", DikcizBridges.revision(state))
            .put("corrupt", DikcizBridges.isCorrupt())
            .put("corruptReason", DikcizBridges.corruptReason() ?: JSONObject.NULL)
            .put(
                "termux",
                bridgeJson(context, DikcizBridges.BRIDGE_TERMUX, state)
                    .put("allowedRoots", JSONArray(state.termuxRoots)),
            )
            .put(
                "tasker",
                bridgeJson(context, DikcizBridges.BRIDGE_TASKER, state)
                    .put("inbound", "removed")
                    .put(
                        "legacyAllowedTasks",
                        JSONArray(state.legacyTaskerAllowedTasks),
                    )
                    .put(
                        "legacyInboundEnabled",
                        state.legacyTaskerInboundEnabled,
                    )
                    .put("lastRun", lastTaskerRunJson())
                    .put(
                        "writeEnabled",
                        state.taskerWriteEnabled,
                    )
                    .put(
                        "writePrefix", state.taskerWritePrefix,
                    )
                    .put(
                        "lastWrite",
                        DikcizTaskerProxy.lastWriteJson(),
                    )
                    .put(
                        "proxy",
                        JSONObject()
                            .put(
                                "configured",
                                DikcizTaskerProxy.isConfigured(),
                            )
                            .put("port", DikcizTaskerProxy.PORT)
                            .put(
                                "expectedProjectVersion",
                                DikcizTaskerProxy
                                    .EXPECTED_PROJECT_VERSION,
                            )
                            .put(
                                "lastProbeState",
                                DikcizTaskerProxy.cachedProbe()
                                    ?.state ?: "unprobed",
                            ),
                    ),
            )
            .put(
                "muse",
                bridgeJson(context, DikcizBridges.BRIDGE_MUSE, state)
                    .put(
                        "deepLinkTemplate",
                        state.museDeepLinkTemplate ?: JSONObject.NULL,
                    ),
            )
            .put(
                "share",
                bridgeJson(context, DikcizBridges.BRIDGE_SHARE, state)
                    .put(
                        "destinations",
                        JSONArray(state.shareDestinations.map {
                            it.toJson()
                        }),
                    )
                    .put(
                        "autoForwardTextDestinationId",
                        state.shareAutoForwardTextDestinationId
                            ?: JSONObject.NULL,
                    ),
            )
            .put("termuxResultRejected", DikcizBridgeCounters.termuxResultRejected.get())
    }

    private fun requirePhoneOnly(actor: DikcizActor?, what: String) {
        // Direct owner-UI actor only: a job/playbook wrapping an
        // owner-UI origin is not a phone touch.
        if (actor?.kind != DikcizActorKind.OwnerUi) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "$what is phone-only (owner UI); owner tokens and jobs cannot do it; open " +
                    DikcizSettingsPolicy.phoneOnlyPage(DikcizBridges.TYPE_UPDATE),
            )
        }
    }

    /**
     * Phone-only transitions a patch would make against [state]:
     * enablement flips and dormant-holder reaffirmation.
     */
    internal fun phoneOnlyTransitions(
        patch: JSONObject,
        state: DikcizBridges.State,
    ): List<String> {
        val phoneOnly = mutableListOf<String>()
        for (bridge in DikcizBridges.BRIDGES) {
            val section = patch.optJSONObject(bridge) ?: continue
            if (section.has("enabled") &&
                section.optBoolean("enabled") != state.bridge(bridge).enabled
            ) {
                phoneOnly += "$bridge enablement"
            }
        }
        patch.optJSONObject("tasker")?.let { section ->
            // Write gate/prefix are phone-only on presence, not
            // only on flip: fail closed, no snapshot race.
            if (section.has("writeEnabled")) {
                phoneOnly += "tasker write gate"
            }
            if (section.has("writePrefix")) {
                phoneOnly += "tasker write prefix"
            }
        }
        if ((patch.optJSONArray("reaffirmHolders")?.length() ?: 0) > 0) {
            phoneOnly += "dormant-holder reaffirmation"
        }
        return phoneOnly
    }

    /** Exact dormant-holder id shape (B5 enumeration output). */
    internal fun isHolderId(holder: String): Boolean {
        val kind = holder.substringBefore(':', "")
        val id = holder.substringAfter(':', "")
        return kind in setOf("token", "script", "rule") &&
            id.isNotEmpty() && id.length <= 128 &&
            id.none { it.isISOControl() || it == '*' }
    }

    private fun bridgesUpdate(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        // Handler defense in depth (direct execute bypasses dispatch):
        // derived field class, claim check, owner-only admin.
        val derived = DikcizSettingsPolicy.classify(
            DikcizBridges.TYPE_UPDATE, request,
            DikcizSettingsPolicy.liveSnapshot(),
        )
        if (derived == DikcizSettingsPolicy.FieldClass.Unknown) {
            DikcizNativeCommands.invalid("patch has unknown fields")
        }
        DikcizSettingsPolicy.fieldClassClaimError(
            DikcizBridges.TYPE_UPDATE, request, derived,
        )?.let { DikcizNativeCommands.invalid(it) }
        if (actor?.effective?.isOwner != true) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "bridge administration is owner-only",
            )
        }
        val patch = request.getJSONObject("patch")
        val current = DikcizBridges.state()
        request.optString("expectedRevision").takeIf { it.isNotEmpty() }?.let {
            if (it != DikcizBridges.revision(current)) {
                throw DikcizAutomationRequestException(
                    DikcizBridges.ERROR_CONFLICT,
                    "Bridges revision changed; re-read with bridgesGet",
                )
            }
        }
        if (patch.optBoolean("reset", false)) {
            requirePhoneOnly(actor, "Bridge state reset")
            DikcizBridges.update(force = true) { DikcizBridges.State() }
            return bridgesGet(context).put("reset", true)
        }
        if (DikcizBridges.isCorrupt()) {
            throw DikcizAutomationRequestException(
                DikcizBridges.ERROR_CORRUPT,
                "Bridge state is corrupt; reset it from the phone first; open " +
                    DikcizSettingsPolicy.phoneOnlyPage(DikcizBridges.TYPE_UPDATE),
            )
        }
        // Phone-only fields are checked before any mutation, and
        // rechecked inside the update against the state actually
        // being mutated (B6): a concurrent disable must not let an
        // owner-token patch that looked like a no-op enable a
        // bridge or reaffirm a holder.
        phoneOnlyTransitions(patch, current)
            .forEach { requirePhoneOnly(actor, it) }

        val expectedRevision =
            request.optString("expectedRevision").ifEmpty { null }
        val next = DikcizBridges.update { state ->
            // B6 revalidation inside the lock, against the state
            // actually being mutated.
            if (DikcizBridges.isCorrupt()) {
                throw DikcizAutomationRequestException(
                    DikcizBridges.ERROR_CORRUPT,
                    "Bridge state is corrupt; reset it from the phone first; open " +
                        DikcizSettingsPolicy.phoneOnlyPage(DikcizBridges.TYPE_UPDATE),
                )
            }
            if (expectedRevision != null &&
                expectedRevision != DikcizBridges.revision(state)
            ) {
                throw DikcizAutomationRequestException(
                    DikcizBridges.ERROR_CONFLICT,
                    "Bridges revision changed; re-read with bridgesGet",
                )
            }
            phoneOnlyTransitions(patch, state)
                .forEach { requirePhoneOnly(actor, it) }
            var updated = state
            for (bridge in DikcizBridges.BRIDGES) {
                val section = patch.optJSONObject(bridge) ?: continue
                updated = applyBridgeSection(updated, bridge, section)
            }
            patch.optJSONObject("termux")?.let { section ->
                if (section.has("allowedRoots")) {
                    val roots = DikcizBridges.stringList(
                        section, "allowedRoots",
                        DikcizBridges.MAXIMUM_ROOTS, 512,
                    ).map { root ->
                        DikcizBridges.normalizeAbsolutePath(root)
                            ?: throw DikcizAutomationRequestException(
                                "validation_failed",
                                "allowedRoots must be absolute paths with no ..",
                            )
                    }.distinct()
                    if (roots.isEmpty()) {
                        throw DikcizAutomationRequestException(
                            "validation_failed",
                            "allowedRoots cannot be empty; disable the bridge instead",
                        )
                    }
                    updated = updated.copy(termuxRoots = roots)
                }
            }
            patch.optJSONObject("tasker")?.let { section ->
                if (section.has("writeEnabled")) {
                    val value = section.opt("writeEnabled")
                        as? Boolean
                        ?: throw DikcizAutomationRequestException(
                            "validation_failed",
                            "tasker.writeEnabled must be boolean",
                        )
                    updated = updated.copy(
                        taskerWriteEnabled = value,
                    )
                }
                if (section.has("writePrefix")) {
                    val value = section.opt("writePrefix")
                        as? String
                        ?: throw DikcizAutomationRequestException(
                            "validation_failed",
                            "tasker.writePrefix must be a string",
                        )
                    DikcizBridges.taskerWritePrefixError(value)
                        ?.let { error ->
                            throw DikcizAutomationRequestException(
                                "validation_failed", error,
                            )
                        }
                    updated = updated.copy(
                        taskerWritePrefix = value,
                    )
                }
            }
            patch.optJSONObject("muse")?.let { section ->
                if (section.has("deepLinkTemplate")) {
                    val template =
                        section.optString("deepLinkTemplate")
                            .ifEmpty { null }
                    template?.let { value ->
                        DikcizMuseIntegration.templateError(value)
                            ?.let { error ->
                                throw DikcizAutomationRequestException(
                                    "validation_failed", error,
                                )
                            }
                    }
                    updated = updated.copy(
                        museDeepLinkTemplate = template,
                    )
                }
            }
            patch.optJSONObject("share")?.let { section ->
                if (section.has("destinations")) {
                    val destinations = DikcizBridges.objectList(
                        section, "destinations",
                        DikcizBridges.MAXIMUM_DESTINATIONS,
                    ).map { entry ->
                        try {
                            DikcizBridges.parseDestination(entry)
                        } catch (exception: IllegalStateException) {
                            throw DikcizAutomationRequestException(
                                "validation_failed",
                                exception.message ?: "destination invalid",
                                cause = exception,
                            )
                        }
                    }
                    if (destinations.isEmpty() ||
                        destinations.map { it.id.lowercase() }
                            .distinct().size != destinations.size
                    ) {
                        throw DikcizAutomationRequestException(
                            "validation_failed",
                            "destinations must be non-empty with distinct ids",
                        )
                    }
                    // App destinations must resolve to an exported
                    // SEND handler at authoring time (re-checked at
                    // route time).
                    destinations.filter { it.kind == "app" }.forEach {
                        verifyAppDestination(context, it)
                    }
                    updated = updated.copy(shareDestinations = destinations)
                }
                if (section.has("autoForwardTextDestinationId")) {
                    val destinationId =
                        section.optString("autoForwardTextDestinationId")
                            .ifEmpty { null }
                    if (destinationId != null) {
                        val destination = updated.shareDestinations
                            .firstOrNull { it.id == destinationId }
                            ?: throw DikcizAutomationRequestException(
                                "validation_failed",
                                "auto-forward destination is not allowlisted",
                            )
                        if (destination.kind !in setOf("muse", "app")) {
                            throw DikcizAutomationRequestException(
                                "validation_failed",
                                "auto-forward destination must be muse or app kind",
                            )
                        }
                    }
                    updated = updated.copy(
                        shareAutoForwardTextDestinationId = destinationId,
                    )
                }
            }
            patch.optJSONArray("reaffirmHolders")?.let { reaffirm ->
                for (index in 0 until reaffirm.length()) {
                    val entry = reaffirm.optString(index)
                    val bridge = entry.substringBefore(':', "")
                    val holder = entry.substringAfter(':', "")
                    if (bridge !in DikcizBridges.BRIDGES ||
                        !isHolderId(holder)
                    ) {
                        throw DikcizAutomationRequestException(
                            "validation_failed",
                            "reaffirmHolders entries are " +
                                "bridge:(token|script|rule):id",
                        )
                    }
                    val bridgeState = updated.bridge(bridge)
                    val reaffirmed =
                        bridgeState.reaffirmedHolders + holder
                    if (reaffirmed.size >
                        DikcizBridges.MAXIMUM_REAFFIRMED
                    ) {
                        throw DikcizAutomationRequestException(
                            "validation_failed",
                            "reaffirmed holder limit reached",
                        )
                    }
                    updated = updated.withBridge(
                        bridge,
                        bridgeState.copy(
                            reaffirmedHolders = reaffirmed,
                        ),
                    )
                }
            }
            updated
        }
        val result = bridgesGet(context)
        result.put("revision", DikcizBridges.revision(next))
        return result
    }

    private fun applyBridgeSection(
        state: DikcizBridges.State,
        bridge: String,
        section: JSONObject,
    ): DikcizBridges.State {
        val allowed = when (bridge) {
            DikcizBridges.BRIDGE_TERMUX -> setOf("enabled", "allowedRoots")
            DikcizBridges.BRIDGE_TASKER -> setOf(
                "enabled", "writeEnabled", "writePrefix",
            )
            DikcizBridges.BRIDGE_MUSE -> setOf(
                "enabled", "deepLinkTemplate",
            )
            else -> setOf(
                "enabled", "destinations", "autoForwardTextDestinationId",
            )
        }
        val unknown = section.keys().asSequence().toSet() - allowed
        if (unknown.isNotEmpty()) {
            throw DikcizAutomationRequestException(
                "validation_failed",
                "$bridge patch has unknown fields: ${unknown.sorted()}",
            )
        }
        if (!section.has("enabled")) return state
        val enabled = section.optBoolean("enabled")
        val current = state.bridge(bridge)
        if (enabled == current.enabled) return state
        // Enabling bumps the dormant-grant epoch and clears
        // reaffirmations (R4). Disabling keeps the epoch so a
        // later re-enable is a new epoch again.
        val next = if (enabled) {
            DikcizBridges.BridgeState(
                enabled = true,
                epoch = System.currentTimeMillis(),
                reaffirmedHolders = emptySet(),
            )
        } else {
            current.copy(enabled = false)
        }
        return state.withBridge(bridge, next)
    }

    private fun verifyAppDestination(
        context: Context,
        destination: DikcizBridges.Destination,
    ) {
        val packageName = destination.packageName ?: return
        val component = destination.component
            ?.let(ComponentName::unflattenFromString)
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
        val handlers = context.packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName == packageName }
            .filter { it.activityInfo.exported }
        val matches = if (component == null) {
            handlers.isNotEmpty()
        } else {
            handlers.any {
                it.activityInfo.name == component.className
            }
        }
        if (!matches) {
            throw DikcizAutomationRequestException(
                "validation_failed",
                "app destination $packageName has no exported SEND handler",
            )
        }
    }

    // ---- presence ---------------------------------------------------

    internal fun packageInfo(
        context: Context,
        packageName: String,
    ): android.content.pm.PackageInfo? = runCatching {
        context.packageManager.getPackageInfo(packageName, 0)
    }.getOrNull()

    private fun presenceJson(
        context: Context,
        packageName: String,
    ): JSONObject {
        val info = packageInfo(context, packageName)
        return JSONObject()
            .put("packageName", packageName)
            .put(
                "state",
                if (info != null) "installed" else "not_visible_or_not_installed",
            )
            .put("versionName", info?.versionName ?: JSONObject.NULL)
            .put(
                "enabled",
                info?.applicationInfo?.enabled ?: JSONObject.NULL,
            )
    }

    // ---- Termux ------------------------------------------------------

    private data class TermuxRunRecord(
        val runId: String,
        val actor: String,
        val path: String,
        val startedAt: Long,
        @Volatile var state: String = "running",
        @Volatile var exitCode: Int? = null,
    )

    private val termuxRuns = ConcurrentHashMap<String, TermuxRunRecord>()
    private val termuxPending =
        ConcurrentHashMap<String, Pair<String, CountDownLatch>>()
    private val termuxResults = ConcurrentHashMap<String, JSONObject>()

    /**
     * Result receiver entry (non-exported component): accepts a
     * result only for a live run id + 256-bit token match, exactly
     * once. Forged/late/duplicate results are dropped and counted.
     */
    fun onTermuxResult(intent: Intent) {
        val runId = intent.getStringExtra(EXTRA_RUN_ID).orEmpty()
        val token = intent.getStringExtra(EXTRA_RUN_TOKEN).orEmpty()
        val pending = termuxPending[runId]
        if (pending == null ||
            !DikcizBridges.constantTimeEquals(pending.first, token)
        ) {
            DikcizBridgeCounters.termuxResultRejected.incrementAndGet()
            return
        }
        if (termuxPending.remove(runId, pending)) {
            termuxResults[runId] = parseTermuxResultBundle(intent)
            pending.second.countDown()
        } else {
            DikcizBridgeCounters.termuxResultRejected.incrementAndGet()
        }
    }

    internal fun parseTermuxResultBundle(intent: Intent): JSONObject {
        // Termux returns a result Bundle extra; scan extras for a
        // bundle carrying stdout/stderr/exitCode-shaped keys rather
        // than trusting one key spelling across versions. Values
        // are bounded text + exit code only.
        val extras = intent.extras
        var bundle: android.os.Bundle? = null
        if (extras != null) {
            for (key in extras.keySet()) {
                @Suppress("DEPRECATION")
                val value = extras.get(key)
                if (value is android.os.Bundle &&
                    (value.containsKey("stdout") || value.containsKey("err") ||
                        value.containsKey("exitCode"))
                ) {
                    bundle = value
                    break
                }
            }
        }
        fun bounded(key: String, maximum: Int): String? =
            bundle?.getString(key)?.take(maximum)
        val err = bundle?.getInt("err", -1) ?: -1
        val errmsg = bounded("errmsg", 4096)
        val externalAppsDisabled = errmsg?.contains(
            "allow-external-apps", ignoreCase = true,
        ) == true
        return JSONObject()
            .put("stdout", bounded("stdout", 65_536) ?: JSONObject.NULL)
            .put("stderr", bounded("stderr", 65_536) ?: JSONObject.NULL)
            .put(
                "stdoutOriginalLength",
                bundle?.getString("stdout_original_length")?.toLongOrNull()
                    ?: JSONObject.NULL,
            )
            .put(
                "stderrOriginalLength",
                bundle?.getString("stderr_original_length")?.toLongOrNull()
                    ?: JSONObject.NULL,
            )
            .put(
                "exitCode",
                if (bundle?.containsKey("exitCode") == true) {
                    bundle.getInt("exitCode")
                } else {
                    JSONObject.NULL
                },
            )
            .put("err", err)
            .put("errmsg", errmsg ?: JSONObject.NULL)
            .put("externalAppsDisabled", externalAppsDisabled)
    }

    /**
     * Live RUN_COMMAND API probe: permission definition and
     * RunCommandService presence in the installed Termux
     * build, classified by [DikcizBridges.classifyTermuxApi].
     * The Play build has neither, which is why no grant dialog
     * or Settings toggle ever appears for it.
     */
    internal fun termuxApiInfo(
        context: Context,
    ): DikcizBridges.TermuxApiInfo {
        val info = packageInfo(context, DikcizBridges.TERMUX_PACKAGE)
        val permissionDefined = runCatching {
            context.packageManager.getPermissionInfo(
                DikcizBridges.TERMUX_PERMISSION, 0,
            )
        }.isSuccess
        val servicePresent = runCatching {
            context.packageManager.getServiceInfo(
                ComponentName(
                    DikcizBridges.TERMUX_PACKAGE,
                    DikcizBridges.TERMUX_RUN_COMMAND_SERVICE,
                ),
                0,
            )
        }.isSuccess
        return DikcizBridges.classifyTermuxApi(
            installed = info != null,
            versionName = info?.versionName,
            permissionDefined = permissionDefined,
            servicePresent = servicePresent,
        )
    }

    private fun termuxStatus(
        context: Context,
        actor: DikcizActor?,
    ): JSONObject {
        // Status is bridge surface too: disabled/dormant holders
        // get no roots, run history or handler inventory.
        DikcizBridges.requireBridge(actor, DikcizBridges.BRIDGE_TERMUX)
        val state = DikcizBridges.state()
        val api = termuxApiInfo(context)
        return presenceJson(context, DikcizBridges.TERMUX_PACKAGE)
            .put("bridgeEnabled", state.termux.enabled)
            .put("variant", api.variant)
            .put("runCommandApiAvailable", api.runCommandApiAvailable)
            .put(
                "runCommandServicePresent",
                api.runCommandServicePresent,
            )
            .put(
                "runCommandPermissionDefined",
                api.runCommandPermissionDefined,
            )
            .put("detail", api.detail)
            .put(
                "runCommandPermissionGranted",
                context.checkSelfPermission(DikcizBridges.TERMUX_PERMISSION) ==
                    PackageManager.PERMISSION_GRANTED,
            )
            .put(
                "runCommandPermissionRequestedBefore",
                DikcizPermissionUx.requestedBefore(
                    context, DikcizBridges.TERMUX_PERMISSION,
                ),
            )
            .put(
                "runCommandPermissionProtectionLevel",
                runCatching {
                    context.packageManager.getPermissionInfo(
                        DikcizBridges.TERMUX_PERMISSION, 0,
                    ).protectionLevel
                }.getOrNull() ?: JSONObject.NULL,
            )
            .put("allowedRoots", JSONArray(state.termuxRoots))
            .put(
                "allowExternalApps",
                "unverifiable_before_run",
            )
            .put(
                "recentRuns",
                JSONArray(
                    termuxRuns.values.sortedByDescending { it.startedAt }
                        .take(16).map { run ->
                            JSONObject()
                                .put("runId", run.runId)
                                .put("actor", run.actor)
                                .put("path", run.path)
                                .put("startedAt", run.startedAt)
                                .put("state", run.state)
                                .put("exitCode", run.exitCode ?: JSONObject.NULL)
                        },
                ),
            )
    }

    // detekt: boundary - any Termux startService rejection removes the pending entry and converts to bridge_target_unavailable with cause
    @Suppress("TooGenericExceptionCaught")
    private fun termuxRun(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizBridges.requireBridge(actor, DikcizBridges.BRIDGE_TERMUX)
        val state = DikcizBridges.state()
        val path = DikcizBridges.normalizeAbsolutePath(request.getString("path"))
            ?: DikcizNativeCommands.invalid("path is invalid")
        if (!DikcizBridges.pathUnderRoots(path, state.termuxRoots)) {
            throw DikcizAutomationRequestException(
                DikcizBridges.ERROR_NOT_ENROLLED,
                "path is outside the allowlisted Termux roots",
            )
        }
        val workdir = request.optString("workdir").ifEmpty { null }?.let {
            val normalized = DikcizBridges.normalizeAbsolutePath(it)
                ?: DikcizNativeCommands.invalid("workdir is invalid")
            if (!DikcizBridges.pathUnderRoots(normalized, state.termuxRoots)) {
                throw DikcizAutomationRequestException(
                    DikcizBridges.ERROR_NOT_ENROLLED,
                    "workdir is outside the allowlisted Termux roots",
                )
            }
            normalized
        }
        if (packageInfo(context, DikcizBridges.TERMUX_PACKAGE) == null) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Termux is not visible or not installed",
            )
        }
        // API availability before the permission check: on the
        // Google Play build the permission does not exist, so
        // "grant it" advice (Settings toggle, pm grant) is a
        // dead end. Name the real fix instead.
        val api = termuxApiInfo(context)
        if (!api.runCommandApiAvailable) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                api.detail,
            )
        }
        if (context.checkSelfPermission(DikcizBridges.TERMUX_PERMISSION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw DikcizAutomationRequestException(
                "bridge_permission_required",
                "Grant com.termux.permission.RUN_COMMAND in Android " +
                    "Settings > Apps > Frecency > Additional permissions",
            )
        }
        val args = request.optJSONArray("args")?.let { array ->
            Array(array.length()) { array.getString(it) }
        } ?: emptyArray()
        val background = request.optBoolean("background", true)
        val waitForResult = request.optBoolean("waitForResult", true)
        val timeout = request.optInt("timeoutMilliseconds", 30_000)
        val runId = DikcizBridges.newId("termux-")
        val token = DikcizBridges.newSecret()
        val latch = CountDownLatch(1)
        if (waitForResult) termuxPending[runId] = token to latch
        val record = TermuxRunRecord(
            runId, actor?.effective?.label ?: "unknown", path,
            System.currentTimeMillis(),
        )
        termuxRuns[runId] = record
        if (termuxRuns.size > 64) {
            termuxRuns.values.minByOrNull { it.startedAt }?.let {
                termuxRuns.remove(it.runId)
            }
        }
        val intent = Intent("com.termux.RUN_COMMAND")
            .setComponent(
                ComponentName(
                    DikcizBridges.TERMUX_PACKAGE,
                    DikcizBridges.TERMUX_RUN_COMMAND_SERVICE,
                ),
            )
            .putExtra("com.termux.RUN_COMMAND_PATH", path)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", args)
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", background)
            .putExtra(
                "com.termux.RUN_COMMAND_SESSION_ACTION",
                sessionActionValue(request.optString("sessionAction")),
            )
        workdir?.let { intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", it) }
        if (waitForResult) {
            val resultIntent = Intent(
                context, DikcizTermuxResultReceiver::class.java,
            )
                .setAction(ACTION_TERMUX_RESULT)
                .putExtra(EXTRA_RUN_ID, runId)
                .putExtra(EXTRA_RUN_TOKEN, token)
            // Mutable only so Termux can fill in the result bundle;
            // run id + token live in the base intent and are not
            // fill-in-writable. One-shot, unique request code.
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                runId.hashCode(),
                resultIntent,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE,
            )
            intent.putExtra(
                "com.termux.RUN_COMMAND_PENDING_INTENT", pendingIntent,
            )
        }
        try {
            context.startService(intent)
        } catch (exception: RuntimeException) {
            termuxPending.remove(runId)
            record.state = "submit_failed"
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Termux RunCommandService could not be started: " +
                    exception.javaClass.simpleName,
                cause = exception,
            )
        }
        if (!waitForResult) {
            record.state = "submitted"
            return JSONObject()
                .put("state", "submitted")
                .put("runId", runId)
                .put("outcomeKnown", false)
        }
        val completed = latch.await(timeout.toLong(), TimeUnit.MILLISECONDS)
        termuxPending.remove(runId)
        if (!completed) {
            record.state = "timeout"
            return JSONObject()
                .put("state", "timeout")
                .put("runId", runId)
                .put("outcomeKnown", false)
                .put(
                    "detail",
                    "No result within ${timeout}ms. Termux may be " +
                        "waiting on allow-external-apps, draw-over-apps " +
                        "for foreground sessions, or a long command.",
                )
        }
        val result = termuxResults.remove(runId) ?: JSONObject()
        // T3-3 (B14): Termux delivers output only in the result
        // bundle, never streamed; forward it to the owning job's
        // live tail when this run is a job inner command.
        result.optString("stdout").takeIf { it.isNotEmpty() }
            ?.let(DikcizCommandJobs::forwardOutputText)
        result.optString("stderr").takeIf { it.isNotEmpty() }
            ?.let(DikcizCommandJobs::forwardOutputText)
        val exitCode = result.opt("exitCode") as? Int
        record.exitCode = exitCode
        record.state = when {
            result.optBoolean("externalAppsDisabled") ->
                "termux_external_apps_disabled"
            result.optInt("err", -1) != -1 -> "termux_error"
            else -> "completed"
        }
        return result
            .put("state", record.state)
            .put("runId", runId)
            .put("outcomeKnown", true)
            .put("background", background)
    }

    internal fun sessionActionValue(name: String): String = when (name) {
        "keepCurrentSessionAndOpenActivity" -> "1"
        "switchToNewSessionAndDontOpenActivity" -> "2"
        "keepCurrentSessionAndDontOpenActivity" -> "3"
        else -> "0"
    }

    // ---- Tasker -------------------------------------------------------
    //
    // General bridge (0.98.0): any named task runs when the
    // phone-only gate is on and the caller holds the explicit
    // command.taskerRun grant. No per-task allowlist, no inbound
    // path. The outcome is honestly "submitted": Tasker gives no
    // authenticated completion signal, so none is claimed.

    internal fun installedTaskerPackage(context: Context): String? =
        listOf(
            DikcizBridges.TASKER_PACKAGE,
            DikcizBridges.TASKER_PACKAGE_MARKET,
        ).firstOrNull { packageInfo(context, it) != null }

    /** Last Tasker run outcome, process-local, names only. */
    internal data class TaskerRunRecord(
        val taskName: String,
        val outcome: String,
        val variableNames: List<String>,
        val at: Long,
    )

    @Volatile private var lastTaskerRun: TaskerRunRecord? = null

    internal fun lastTaskerRunJson(): Any {
        val record = lastTaskerRun ?: return JSONObject.NULL
        return JSONObject()
            .put("taskName", record.taskName)
            .put("outcome", record.outcome)
            .put("variableNames", JSONArray(record.variableNames))
            .put("at", record.at)
    }

    internal fun resetTaskerRunForTest() {
        lastTaskerRun = null
    }

    private fun recordTaskerRun(
        taskName: String,
        outcome: String,
        variableNames: List<String>,
    ) {
        lastTaskerRun = TaskerRunRecord(
            taskName, outcome, variableNames.take(16),
            System.currentTimeMillis(),
        )
    }

    /**
     * Pure variable mapping for a taskerRun request: parameters
     * become %par1.. in order, variables become %name with typed
     * values rendered as Tasker strings (booleans true/false,
     * integral numbers without a decimal point). Returns
     * (varNames, varValues, bareVariableNames). Values are for
     * the broadcast only; audit/result carry names, never values.
     */
    internal fun taskerVariableEntries(
        request: JSONObject,
    ): Triple<List<String>, List<String>, List<String>> {
        val names = mutableListOf<String>()
        val values = mutableListOf<String>()
        request.optJSONArray("parameters")?.let { parameters ->
            for (index in 0 until parameters.length()) {
                names += "%par${index + 1}"
                values += parameters.getString(index)
            }
        }
        val bare = mutableListOf<String>()
        request.optJSONObject("variables")?.let { variables ->
            variables.keys().asSequence().sorted().forEach { name ->
                bare += name
                names += "%$name"
                values += when (val value = variables.opt(name)) {
                    is Boolean -> value.toString()
                    is Number -> {
                        val double = value.toDouble()
                        if (double == Math.floor(double) &&
                            Math.abs(double) < 1e15
                        ) {
                            double.toLong().toString()
                        } else {
                            value.toString()
                        }
                    }
                    else -> value.toString()
                }
            }
        }
        return Triple(names, values, bare)
    }

    private fun taskerRunIntent(
        taskerPackage: String,
        taskName: String,
        names: List<String>,
        values: List<String>,
    ): Intent {
        val intent = Intent(DikcizBridges.TASKER_ACTION_TASK)
            .setPackage(taskerPackage)
            .setData(Uri.parse("id:" + DikcizBridges.newId("")))
            .putExtra("version_number", "1.1")
            .putExtra("task_name", taskName)
        if (names.isNotEmpty()) {
            intent.putStringArrayListExtra("varNames", ArrayList(names))
            intent.putStringArrayListExtra("varValues", ArrayList(values))
        }
        return intent
    }

    private fun taskerRun(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val taskName = request.getString("taskName")
        val (names, values, bareNames) = taskerVariableEntries(request)
        try {
            DikcizBridges.requireBridge(actor, DikcizBridges.BRIDGE_TASKER)
        } catch (exception: DikcizAutomationRequestException) {
            recordTaskerRun(taskName, "refused_gate", bareNames)
            throw exception
        }
        val taskerPackage = installedTaskerPackage(context)
        if (taskerPackage == null) {
            recordTaskerRun(taskName, "not_installed", bareNames)
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Tasker is not visible or not installed",
            )
        }
        if (context.checkSelfPermission(DikcizBridges.TASKER_PERMISSION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            recordTaskerRun(taskName, "refused_permission", bareNames)
            throw DikcizAutomationRequestException(
                "bridge_permission_required",
                "Grant net.dinglisch.android.tasker.PERMISSION_RUN_TASKS " +
                    "and enable Tasker Misc > Allow External Access",
            )
        }
        val intent = taskerRunIntent(taskerPackage, taskName, names, values)
        if (request.has("priority")) {
            intent.putExtra("task_priority", request.getInt("priority"))
        }
        // Android drops an unreceived broadcast silently, so
        // "submitted" is only claimed with a receiver to take it.
        val receivers = context.packageManager
            .queryBroadcastReceivers(intent, 0).size
        if (receivers == 0) {
            recordTaskerRun(taskName, "no_receiver", bareNames)
            throw DikcizAutomationRequestException(
                "tasker_no_receiver",
                "No broadcast receiver for action " +
                    "${DikcizBridges.TASKER_ACTION_TASK} in package " +
                    "$taskerPackage; nothing was sent",
            )
        }
        context.sendBroadcast(intent)
        recordTaskerRun(taskName, "submitted", bareNames)
        return JSONObject()
            .put("outcome", "submitted")
            .put("state", "submitted")
            .put("delivered", false)
            .put("receivers", receivers)
            .put("task", taskName)
            .put("taskName", taskName)
            .put("variablesSent", JSONArray(bareNames))
            .put(
                "parametersSent",
                request.optJSONArray("parameters")?.length() ?: 0,
            )
            .put(
                "detail",
                "Broadcast receiver verified present and the " +
                    "broadcast sent. Completion is not authenticated " +
                    "by Tasker and is not claimed; if nothing fires, " +
                    "check that the task exists under that exact name " +
                    "and that Tasker Misc > Allow External Access is on.",
            )
    }

    /**
     * Pure status document (unit-testable). externalAccess is
     * honestly "unknown": Tasker's Allow External Access setting
     * is not readable and status never probes it with a real task.
     */
    internal fun taskerStatusJson(
        installedPackage: String?,
        versionName: String?,
        permissionGranted: Boolean,
        gateEnabled: Boolean,
        corrupt: Boolean,
        lastRun: Any,
        proxy: JSONObject = JSONObject()
            .put("state", "not_configured")
            .put("port", DikcizTaskerProxy.PORT),
        writeEnabled: Boolean = false,
        writePrefix: String =
            DikcizBridges.DEFAULT_TASKER_WRITE_PREFIX,
        lastWrite: Any = JSONObject.NULL,
    ): JSONObject = JSONObject()
        .put("installed", installedPackage != null)
        .put("package", installedPackage ?: JSONObject.NULL)
        .put("version", versionName ?: JSONObject.NULL)
        .put("runTasksPermission", permissionGranted)
        .put("externalAccess", "unknown")
        .put(
            "externalAccessDetail",
            "Tasker Misc > Allow External Access cannot be read " +
                "by Frecency and is not probed. If a run reports " +
                "submitted and nothing fires, check that the task " +
                "exists and that this setting is on.",
        )
        .put("gateEnabled", gateEnabled)
        .put("bridgeEnabled", gateEnabled)
        .put("corrupt", corrupt)
        .put("proxy", proxy)
        .put(
            "write",
            JSONObject()
                .put("enabled", writeEnabled && gateEnabled)
                .put("gateEnabled", writeEnabled)
                .put("prefix", writePrefix)
                .put(
                    "detail",
                    "Separate phone-only write gate, default " +
                        "off. put/delete additionally require " +
                        "the prefix; import requires snapshot-" +
                        "sha confirmation. Writes report " +
                        "persisted=false until saved in the " +
                        "Tasker editor.",
                )
                .put("lastWrite", lastWrite),
        )
        .put("inbound", "removed")
        .put("lastRun", lastRun)

    private fun taskerStatus(context: Context): JSONObject {
        // No requireBridge: status must report the gate state
        // itself, including gate-off. The explicit
        // command.taskerStatus grant is the pipeline gate.
        val state = DikcizBridges.state()
        val taskerPackage = installedTaskerPackage(context)
        return taskerStatusJson(
            installedPackage = taskerPackage,
            versionName = taskerPackage?.let {
                packageInfo(context, it)?.versionName
            },
            permissionGranted =
                context.checkSelfPermission(
                    DikcizBridges.TASKER_PERMISSION,
                ) == PackageManager.PERMISSION_GRANTED,
            gateEnabled = state.tasker.enabled &&
                !DikcizBridges.isCorrupt(),
            corrupt = DikcizBridges.isCorrupt(),
            lastRun = lastTaskerRunJson(),
            // Cached authenticated ping (30s); status is the
            // explicit-grant surface allowed to probe. Chrome
            // render never probes.
            proxy = DikcizTaskerProxy.statusJson(
                DikcizTaskerProxy.probe(),
            ),
            writeEnabled = state.taskerWriteEnabled &&
                !DikcizBridges.isCorrupt(),
            writePrefix = state.taskerWritePrefix,
            lastWrite = DikcizTaskerProxy.lastWriteJson(),
        )
    }

    /**
     * Gate first, socket second: a gate-off read refuses before
     * any connection attempt, exactly like taskerRun. Proxy
     * failures keep their distinct codes (down vs unauthorized
     * vs not_configured) instead of collapsing into one error.
     */
    private fun taskerProxyRead(
        context: Context,
        actor: DikcizActor?,
        read: () -> JSONObject,
    ): JSONObject {
        DikcizBridges.requireBridge(
            actor, DikcizBridges.BRIDGE_TASKER,
        )
        if (installedTaskerPackage(context) == null) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Tasker is not visible or not installed",
            )
        }
        return try {
            read()
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            throw DikcizAutomationRequestException(
                exception.code,
                exception.message ?: "Tasker proxy read failed",
                cause = exception,
            )
        }
    }

    /**
     * Write path gates, in order, all before any socket: bridge
     * gate (incl. dormant-holder suspension), separate write
     * gate, Tasker installed. Proxy failures keep distinct
     * codes.
     */
    private fun taskerProxyWrite(
        context: Context,
        actor: DikcizActor?,
        write: () -> JSONObject,
    ): JSONObject {
        DikcizBridges.requireBridge(
            actor, DikcizBridges.BRIDGE_TASKER,
        )
        DikcizBridges.requireTaskerWriteGate()
        if (installedTaskerPackage(context) == null) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Tasker is not visible or not installed",
            )
        }
        return try {
            write()
        } catch (exception: DikcizTaskerProxy.ProxyException) {
            throw DikcizAutomationRequestException(
                exception.code,
                exception.message ?: "Tasker proxy write failed",
                cause = exception,
            )
        }
    }

    // ---- Muse -----------------------------------------------------------

    internal fun museHandlers(
        context: Context,
        action: String,
    ): List<ComponentName> {
        val intent = Intent(action).setType("text/plain")
            .setPackage(DikcizBridges.MUSE_PACKAGE)
        if (action == Intent.ACTION_PROCESS_TEXT) {
            intent.putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        }
        return runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.exported }
                .map {
                    ComponentName(
                        it.activityInfo.packageName, it.activityInfo.name,
                    )
                }
        }.getOrDefault(emptyList())
    }

    private fun museStatus(
        context: Context,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizBridges.requireBridge(actor, DikcizBridges.BRIDGE_MUSE)
        val state = DikcizBridges.state()
        val launch = context.packageManager
            .getLaunchIntentForPackage(DikcizBridges.MUSE_PACKAGE)
        val assistant = DikcizAssistantChoice.read(context)
        return presenceJson(context, DikcizBridges.MUSE_PACKAGE)
            .put("bridgeEnabled", state.muse.enabled)
            .put(
                "assistantComponent",
                assistant.component ?: JSONObject.NULL,
            )
            .put(
                "assistantMode",
                DikcizAssistantChoice.mode(
                    assistant, launch != null,
                ).name.lowercase(),
            )
            .put("launchable", launch != null)
            .put(
                "shareHandlers",
                JSONArray(
                    museHandlers(context, Intent.ACTION_SEND)
                        .map { it.flattenToString() },
                ),
            )
            .put(
                "processTextHandlers",
                JSONArray(
                    museHandlers(context, Intent.ACTION_PROCESS_TEXT)
                        .map { it.flattenToString() },
                ),
            )
            .put(
                "viewHandlers",
                JSONArray(
                    museViewHandlers(context)
                        .map { it.flattenToString() },
                ),
            )
            .put(
                "deepLinkConfigured",
                state.museDeepLinkTemplate != null,
            )
            .put(
                "deepLinks",
                if (state.museDeepLinkTemplate != null) {
                    "owner_template_package_pinned"
                } else {
                    "not_configured"
                },
            )
            .put(
                "dictationAvailable",
                dictationAvailable(context),
            )
            .put(
                "askNotificationPosted",
                askNotificationActive(context),
            )
    }

    /** Exported VIEW handlers in the Muse package (no data). */
    internal fun museViewHandlers(
        context: Context,
    ): List<ComponentName> {
        val intent = Intent(Intent.ACTION_VIEW)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(DikcizBridges.MUSE_PACKAGE)
        return runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.exported }
                .map {
                    ComponentName(
                        it.activityInfo.packageName, it.activityInfo.name,
                    )
                }
        }.getOrDefault(emptyList())
    }

    internal fun dictationAvailable(context: Context): Boolean {
        val intent = Intent(
            android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH,
        )
        return runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
                .isNotEmpty()
        }.getOrDefault(false)
    }

    private fun askNotificationActive(context: Context): Boolean {
        val manager = context.getSystemService(
            android.app.NotificationManager::class.java,
        ) ?: return false
        return runCatching {
            manager.activeNotifications.any {
                it.id == DikcizNotificationIds.ASK_MUSE
            }
        }.getOrDefault(false)
    }

    /** Shared Muse open path for commands, cards, search, share. */
    fun openMuse(
        context: Context,
        action: String,
        text: String?,
        requireBridge: Boolean,
        actor: DikcizActor?,
        chatId: String? = null,
    ): JSONObject {
        if (requireBridge) {
            DikcizBridges.requireBridge(actor, DikcizBridges.BRIDGE_MUSE)
        }
        val launch = context.packageManager
            .getLaunchIntentForPackage(DikcizBridges.MUSE_PACKAGE)
        // G9: only where text and links are sent follows the
        // assistant choice; launch, dictate and the Ask
        // notification stay with Muse and still need it.
        val assistant = DikcizAssistantChoice.read(context)
        val assistantMode = DikcizAssistantChoice.mode(
            assistant, launch != null,
        )
        if (action == "deepLink") {
            return openMuseDeepLink(
                context, launch, text, chatId,
                assistant, assistantMode,
            )
        }
        if (launch == null &&
            !(action in setOf("shareText", "processText") &&
                !text.isNullOrEmpty())
        ) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Muse is not visible or not installed",
            )
        }
        if (action == "dictate") {
            if (!dictationAvailable(context)) {
                startActivity(context, launch!!)
                return JSONObject()
                    .put("state", "launched")
                    .put("action", "launch")
                    .put("fallback", true)
                    .put("reason", "no_speech_recognizer")
            }
            startActivity(
                context,
                Intent(context, DikcizDictationActivity::class.java),
            )
            return JSONObject()
                .put("state", "dictation_started")
                .put("action", "dictate")
                .put("fallback", false)
                .put(
                    "note",
                    "Transcript goes to Muse's SEND handler; " +
                        "Frecency stores nothing.",
                )
        }
        if (action == "askNotification") {
            val posted = DikcizAskMuse.post(context)
            return JSONObject()
                .put(
                    "state",
                    if (posted) "posted" else "not_posted",
                )
                .put("action", "askNotification")
                .put("fallback", false)
                .apply {
                    if (!posted) {
                        put(
                            "reason",
                            "notification_permission_or_channel_off",
                        )
                    }
                }
        }
        if (action == "launch" || text.isNullOrEmpty()) {
            startActivity(context, launch!!)
            return JSONObject()
                .put("state", "launched")
                .put("action", "launch")
                .put("fallback", action != "launch")
        }
        val handlerAction = if (action == "processText") {
            Intent.ACTION_PROCESS_TEXT
        } else {
            Intent.ACTION_SEND
        }
        val chosen = assistant.componentName()
            .takeIf { assistantMode == DikcizAssistantMode.Chosen }
        val handler = chosen
            ?: museHandlers(context, handlerAction).firstOrNull()
        if (handler == null ||
            assistantMode == DikcizAssistantMode.Chooser
        ) {
            // No choice and no Muse: offer a chooser rather
            // than failing the send.
            val send = Intent(handlerAction).setType("text/plain")
            if (action == "processText") {
                send.putExtra(Intent.EXTRA_PROCESS_TEXT, text)
                send.putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
            } else {
                send.putExtra(Intent.EXTRA_TEXT, text)
            }
            if (launch == null) {
                startActivity(
                    context,
                    Intent.createChooser(send, null),
                )
                return JSONObject()
                    .put("state", "chooser_shown")
                    .put("action", action)
                    .put("fallback", true)
                    .put("reason", "no_assistant_chosen_muse_absent")
                    .put("textDigest", DikcizBridges.sha256Hex(text))
            }
            startActivity(context, launch)
            return JSONObject()
                .put("state", "launched")
                .put("action", "launch")
                .put("fallback", true)
                .put(
                    "reason",
                    "no_exported_${action}_handler_in_muse_package",
                )
        }
        val intent = Intent(handlerAction)
            .setComponent(handler)
            .setType("text/plain")
        if (action == "processText") {
            intent.putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            intent.putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        } else {
            intent.putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(context, intent)
        return JSONObject()
            .put("state", "submitted")
            .put("action", action)
            .put("component", handler.flattenToString())
            .put("fallback", false)
            .put("textDigest", DikcizBridges.sha256Hex(text))
    }

    /**
     * Chat deep link via the owner template, resolved
     * package-pinned to Muse. No template, an unexpandable
     * template, or no exported Muse handler for the expanded
     * URI all fall back to a plain launch, reported as such.
     * The expanded URI itself is never returned (it can carry
     * the chat id); only its digest.
     */
    private fun openMuseDeepLink(
        context: Context,
        launch: Intent?,
        text: String?,
        chatId: String?,
        assistant: DikcizAssistantSettings =
            DikcizAssistantSettings(),
        assistantMode: DikcizAssistantMode =
            DikcizAssistantMode.DefaultMuse,
    ): JSONObject {
        fun fallback(reason: String): JSONObject {
            if (launch == null) {
                throw DikcizAutomationRequestException(
                    "bridge_target_unavailable",
                    "Muse is not visible or not installed",
                )
            }
            startActivity(context, launch)
            return JSONObject()
                .put("state", "launched")
                .put("action", "launch")
                .put("fallback", true)
                .put("reason", reason)
        }
        val template = DikcizBridges.state().museDeepLinkTemplate
            ?: return fallback("deep_link_not_configured")
        val expanded = DikcizMuseIntegration.expand(
            template, chatId, text,
        ) ?: return fallback("deep_link_template_unexpandable")
        val uri = runCatching { Uri.parse(expanded) }.getOrNull()
            ?: return fallback("deep_link_uri_invalid")
        val targetPackage = assistant.componentName()
            ?.takeIf { assistantMode == DikcizAssistantMode.Chosen }
            ?.packageName ?: DikcizBridges.MUSE_PACKAGE
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(targetPackage)
        val handler = runCatching {
            context.packageManager.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.exported }
                .firstOrNull()
        }.getOrNull()
        if (handler == null) {
            if (assistantMode == DikcizAssistantMode.Chooser) {
                val view = Intent(Intent.ACTION_VIEW, uri)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                startActivity(
                    context,
                    Intent.createChooser(view, null),
                )
                return JSONObject()
                    .put("state", "chooser_shown")
                    .put("action", "deepLink")
                    .put("fallback", true)
                    .put("reason", "no_assistant_chosen_muse_absent")
                    .put("uriDigest", DikcizBridges.sha256Hex(expanded))
            }
            return fallback(
                "no_exported_view_handler_for_deep_link_in_assistant_package",
            )
        }
        intent.setComponent(
            ComponentName(
                handler.activityInfo.packageName,
                handler.activityInfo.name,
            ),
        )
        startActivity(context, intent)
        return JSONObject()
            .put("state", "submitted")
            .put("action", "deepLink")
            .put(
                "component",
                ComponentName(
                    handler.activityInfo.packageName,
                    handler.activityInfo.name,
                ).flattenToString(),
            )
            .put("fallback", false)
            .put("uriDigest", DikcizBridges.sha256Hex(expanded))
    }

    private fun museOpen(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject = openMuse(
        context,
        request.getString("action"),
        request.optString("text").ifEmpty { null },
        requireBridge = true,
        actor = actor,
        chatId = request.optString("chatId").ifEmpty { null },
    )

    // detekt: boundary - any activity-start rejection converts to bridge_target_unavailable with cause; the main-thread hop captures and rethrows to the caller
    @Suppress("TooGenericExceptionCaught")
    private fun startActivity(context: Context, intent: Intent) {
        // Stream copying runs off the main thread; the launch
        // itself hops back so background-activity-launch rules
        // see the foreground launcher, not a worker thread.
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val latch = CountDownLatch(1)
            var failure: RuntimeException? = null
            Handler(Looper.getMainLooper()).post {
                try {
                    startActivity(context, intent)
                } catch (exception: RuntimeException) {
                    failure = exception
                } finally {
                    latch.countDown()
                }
            }
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw DikcizAutomationRequestException(
                    "bridge_target_unavailable",
                    "Activity start timed out",
                )
            }
            failure?.let { throw it }
            return
        }
        val foreground = DikcizForegroundActivity.current(context)
        val target = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            (foreground ?: context).startActivity(target)
            // A-2: bridge/Tasker/share starts end the
            // graph session; never learned, never linked
            // across.
            DikcizGraphSessionHooks.notifyUnknownStart()
        } catch (exception: RuntimeException) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Activity could not be started: " +
                    exception.javaClass.simpleName,
                cause = exception,
            )
        }
    }

    // ---- Roles -----------------------------------------------------------

    private val ROLES = listOf(
        "home" to RoleManager.ROLE_HOME,
        "sms" to RoleManager.ROLE_SMS,
        "browser" to RoleManager.ROLE_BROWSER,
        "dialer" to RoleManager.ROLE_DIALER,
        "assistant" to RoleManager.ROLE_ASSISTANT,
    )

    private fun rolesList(context: Context): JSONObject {
        val roleManager = context.getSystemService(RoleManager::class.java)
        val roles = JSONArray()
        for ((name, role) in ROLES) {
            val available = runCatching {
                roleManager?.isRoleAvailable(role) == true
            }.getOrDefault(false)
            val held = runCatching {
                roleManager?.isRoleHeld(role) == true
            }.getOrDefault(false)
            // RoleManager.getRoleHolders is not public API; the
            // HOME holder is resolvable through the HOME intent,
            // other holders are honestly unknown.
            val holders = if (name == "home") {
                runCatching {
                    val resolved = context.packageManager.resolveActivity(
                        Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME),
                        PackageManager.MATCH_DEFAULT_ONLY,
                    )
                    listOfNotNull(resolved?.activityInfo?.packageName)
                }.getOrNull()
            } else {
                null
            }
            roles.put(
                JSONObject()
                    .put("role", name)
                    .put("available", available)
                    .put("heldByFrecency", held)
                    .put(
                        "holders",
                        holders?.let { JSONArray(it) } ?: JSONObject.NULL,
                    )
                    .put(
                        "holderState",
                        if (holders == null) "unknown" else "known",
                    )
                    .put(
                        "requestableByFrecency",
                        name == "home",
                    )
                    .apply {
                        if (name != "home") {
                            put(
                                "note",
                                "role_not_held_by_design: Frecency does " +
                                    "not declare the $name role component set",
                            )
                        }
                    },
            )
        }
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        return JSONObject()
            .put("roles", roles)
            .put(
                "shortcutHostPermission",
                launcherApps?.hasShortcutHostPermission() ?: false,
            )
    }

    // detekt: boundary - any role-dialog start rejection converts to bridge_target_unavailable with cause
    @Suppress("TooGenericExceptionCaught")
    private fun roleRequest(context: Context, request: JSONObject): JSONObject {
        val role = request.getString("role")
        if (role != "home") {
            startActivity(
                context,
                Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            )
            return JSONObject()
                .put("state", "settings_opened")
                .put("role", role)
                .put("requested", false)
                .put(
                    "reason",
                    "role_not_held_by_design: only HOME is requestable " +
                        "by Frecency; requesting roles for other apps " +
                        "is not an Android capability",
                )
        }
        val roleManager = context.getSystemService(RoleManager::class.java)
            ?: throw DikcizAutomationRequestException(
                "bridge_target_unavailable", "RoleManager unavailable",
            )
        if (roleManager.isRoleHeld(RoleManager.ROLE_HOME)) {
            return JSONObject()
                .put("state", "already_held")
                .put("role", role)
                .put("verified", true)
        }
        if (!roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "HOME role is not available on this device",
            )
        }
        val activity = DikcizForegroundActivity.current(context)
            ?: throw DikcizAutomationRequestException(
                "foreground_required",
                "Role request needs the owner foreground activity",
            )
        val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)
        try {
            activity.startActivity(intent)
            DikcizGraphSessionHooks.notifyUnknownStart()
        } catch (exception: RuntimeException) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Role request dialog could not be started",
                cause = exception,
            )
        }
        return JSONObject()
            .put("state", "requested")
            .put("role", role)
            .put("verified", false)
            .put(
                "detail",
                "Owner confirms in the system dialog; verify with rolesList",
            )
    }

    // ---- Shortcuts ---------------------------------------------------------

    private fun requireShortcutHost(context: Context): LauncherApps {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
            ?: throw DikcizAutomationRequestException(
                "bridge_target_unavailable", "LauncherApps unavailable",
            )
        if (!launcherApps.hasShortcutHostPermission()) {
            throw DikcizAutomationRequestException(
                "shortcut_host_permission_required",
                "Frecency is not the default launcher, so Android " +
                    "does not expose other apps' shortcuts to it",
            )
        }
        return launcherApps
    }

    private fun shortcutJson(shortcut: ShortcutInfo): JSONObject = JSONObject()
        .put("packageName", shortcut.`package`)
        .put("shortcutId", shortcut.id)
        .put(
            "shortLabel",
            shortcut.shortLabel?.toString()?.take(120) ?: JSONObject.NULL,
        )
        .put(
            "longLabel",
            shortcut.longLabel?.toString()?.take(200) ?: JSONObject.NULL,
        )
        .put("enabled", shortcut.isEnabled)
        .put("dynamic", shortcut.isDynamic)
        .put("manifest", shortcut.isDeclaredInManifest)
        .put("pinned", shortcut.isPinned)
        .put(
            "activity",
            shortcut.activity?.flattenToString() ?: JSONObject.NULL,
        )
        .put("rank", shortcut.rank)
        .put(
            "disabledMessage",
            shortcut.disabledMessage?.toString()?.take(200)
                ?: JSONObject.NULL,
        )

    /** Exact profile handle for optional userSerial (P2.2). */
    private fun shortcutUserHandle(
        context: Context,
        request: JSONObject,
    ): android.os.UserHandle? {
        val serial = request.optLong("userSerial", 0L)
        return AppShortcutFetcher.resolveUserHandle(context, serial)
    }

    private fun appShortcuts(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        if (launcherApps == null ||
            !launcherApps.hasShortcutHostPermission()
        ) {
            return JSONObject()
                .put("available", false)
                .put("reason", "shortcut_host_permission_required")
                .put("items", JSONArray())
                .put("hasMore", false)
        }
        val packageName = request.optString("packageName").ifEmpty { null }
        val hidden = DikcizHiddenApps.visibleTo(context, actor)
        if (packageName != null && packageName in hidden) {
            return JSONObject()
                .put("available", true)
                .put("items", JSONArray())
                .put("hasMore", false)
        }
        val query = LauncherApps.ShortcutQuery()
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
        packageName?.let { query.setPackage(it) }
        val handle = shortcutUserHandle(context, request)
            ?: return JSONObject()
                .put("available", false)
                .put("reason", "unknown_user_profile")
                .put("items", org.json.JSONArray())
                .put("hasMore", false)
        val shortcuts = runCatching {
            launcherApps.getShortcuts(query, handle).orEmpty()
        }.getOrDefault(emptyList())
            .filter { it.`package` !in hidden }
        val needle = request.optString("query").lowercase()
        val filtered = if (needle.isEmpty()) {
            shortcuts
        } else {
            shortcuts.filter { shortcut ->
                shortcut.id.lowercase().contains(needle) ||
                    shortcut.shortLabel?.toString()?.lowercase()
                        ?.contains(needle) == true ||
                    shortcut.`package`.lowercase().contains(needle)
            }
        }.sortedWith(
            compareBy<ShortcutInfo> { it.`package` }.thenBy { it.rank },
        )
        return DikcizNativeCommands.page(filtered, request) { shortcut ->
            shortcutJson(shortcut)
        }.put("available", true)
    }

    // detekt: boundary - any shortcut-start rejection converts to bridge_target_unavailable with cause
    @Suppress("TooGenericExceptionCaught")
    private fun shortcutLaunch(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val launcherApps = requireShortcutHost(context)
        val packageName = request.getString("packageName")
        val shortcutId = request.getString("shortcutId")
        if (packageName in DikcizHiddenApps.visibleTo(context, actor)) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Hidden app shortcuts require hidden authority",
            )
        }
        try {
            val handle = shortcutUserHandle(context, request)
                ?: throw DikcizAutomationRequestException(
                    "bridge_target_unavailable", "Unknown user profile",
                )
            launcherApps.startShortcut(
                packageName, shortcutId, null, null, handle,
            )
            DikcizGraphSessionHooks.notifyUnknownStart()
        } catch (exception: RuntimeException) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Shortcut could not be started: " +
                    exception.javaClass.simpleName,
                cause = exception,
            )
        }
        return JSONObject()
            .put("state", "submitted")
            .put("packageName", packageName)
            .put("shortcutId", shortcutId)
    }

    // detekt: boundary - any shortcut-pin rejection converts to bridge_target_unavailable with cause
    @Suppress("TooGenericExceptionCaught")
    private fun shortcutPin(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val launcherApps = requireShortcutHost(context)
        val packageName = request.getString("packageName")
        val shortcutId = request.getString("shortcutId")
        val pinned = request.optBoolean("pinned", true)
        if (packageName in DikcizHiddenApps.visibleTo(context, actor)) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Hidden app shortcuts require hidden authority",
            )
        }
        val query = LauncherApps.ShortcutQuery()
            .setPackage(packageName)
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
        val handle = shortcutUserHandle(context, request)
            ?: throw DikcizAutomationRequestException(
                "bridge_target_unavailable", "Unknown user profile",
            )
        val existing = runCatching {
            launcherApps.getShortcuts(query, handle).orEmpty()
        }.getOrDefault(emptyList())
        val target = existing.firstOrNull { it.id == shortcutId }
            ?: throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Shortcut not found for package",
            )
        val pinnedIds = existing.filter { it.isPinned }.map { it.id }
            .toMutableSet()
        if (pinned) pinnedIds += shortcutId else pinnedIds -= shortcutId
        try {
            launcherApps.pinShortcuts(
                packageName, pinnedIds.toList(), handle,
            )
        } catch (exception: RuntimeException) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Shortcut pin failed: " + exception.javaClass.simpleName,
                cause = exception,
            )
        }
        val result = JSONObject()
            .put("state", if (pinned) "pinned" else "unpinned")
            .put("packageName", packageName)
            .put("shortcutId", shortcutId)
            .put("pinnedShortcutIds", JSONArray(pinnedIds.sorted()))
            .put("targetEnabled", target.isEnabled)
        if (pinned && request.optBoolean("placeTile", false)) {
            result.put(
                "tile",
                placeShortcutTile(context, target, actor),
            )
        }
        return result
    }

    /**
     * Place (or find) the pinned-shortcut home tile for
     * [target] on the selected page. Deduped by
     * package+shortcutId; first free cell via the grid engine;
     * a full/locked page reports tile_not_placed, never a
     * silent overwrite.
     */
    private fun placeShortcutTile(
        context: Context,
        target: ShortcutInfo,
        actor: DikcizActor?,
    ): JSONObject {
        val store = HomeConfigStore(context)
        return store.withConfigurationLock {
            val configuration = store.loadOrCreate()
            val existing = configuration.pages.firstNotNullOfOrNull { page ->
                page.widgets.filterIsInstance<AppHomeWidget>()
                    .firstOrNull { widget ->
                        widget.shortcutId == target.id &&
                            dikcizPackageOfComponent(widget.component) ==
                            target.`package`
                    }?.let { page.id to it }
            }
            if (existing != null) {
                return@withConfigurationLock JSONObject()
                    .put("state", "already_placed")
                    .put("pageId", existing.first)
                    .put("widgetId", existing.second.id)
            }
            val page = configuration.selectedPage()
                ?: configuration.pages.firstOrNull()
                ?: return@withConfigurationLock JSONObject()
                    .put("state", "tile_not_placed")
                    .put("reason", "no_page")
            if (page.locked ||
                page.widgets.size >=
                configuration.limits.maxWidgetsPerPage
            ) {
                return@withConfigurationLock JSONObject()
                    .put("state", "tile_not_placed")
                    .put("reason", "page_locked_or_full")
                    .put("pageId", page.id)
            }
            val placement = DikcizGridLayoutEngine.place(
                configuration.nativeGrid,
                page.occupiedCells(),
                null,
            )
            val cell = (placement as? DikcizGridPlacement.Placed)
                ?.rectangle
                ?: return@withConfigurationLock JSONObject()
                    .put("state", "tile_not_placed")
                    .put("reason", "page_full")
                    .put("pageId", page.id)
            val label = target.shortLabel?.toString()?.trim()
                ?.ifEmpty { null }
                ?: target.longLabel?.toString()?.trim()
                    ?.ifEmpty { null }
                ?: target.id
            val title = label
                .take(configuration.limits.maxTitleCharacters)
            val component = target.activity?.flattenToShortString()
                ?: context.packageManager
                    .getLaunchIntentForPackage(target.`package`)
                    ?.component?.flattenToShortString()
                ?: return@withConfigurationLock JSONObject()
                    .put("state", "tile_not_placed")
                    .put("reason", "no_launch_component")
            val widgetId = "shortcut-" +
                DikcizBridges.sha256Hex(
                    target.`package` + "/" + target.id,
                ).take(12)
            val tile = AppHomeWidget(
                id = widgetId,
                title = title,
                component = component,
                shortcutId = target.id,
                displayStyle = AppWidgetDisplayStyle.IconWithLabel,
                enabled = true,
                cell = cell,
            )
            val next = configuration.replacePage(page.id) {
                it.copy(widgets = it.widgets + tile)
            }
            val effective = actor?.effective
            store.save(
                next,
                DikcizUndoContext(
                    actorLabel = effective?.id ?: "shortcutPin",
                    actorKind = when (effective?.kind) {
                        DikcizActorKind.OwnerUi -> "ownerUi"
                        DikcizActorKind.OwnerToken -> "ownerToken"
                        DikcizActorKind.ScopedToken -> "scopedToken"
                        else -> "ownerUi"
                    },
                    commandType = DikcizBridges.TYPE_SHORTCUT_PIN,
                    summary = "place shortcut tile $title",
                    owner = effective?.isOwner == true,
                ),
            )
            JSONObject()
                .put("state", "placed")
                .put("pageId", page.id)
                .put("widgetId", widgetId)
                .put("title", title)
        }
    }

    private fun ownShortcutsPublish(
        context: Context,
        request: JSONObject,
    ): JSONObject {
        val manager = context.getSystemService(ShortcutManager::class.java)
            ?: throw DikcizAutomationRequestException(
                "bridge_target_unavailable", "ShortcutManager unavailable",
            )
        val shortcuts = request.getJSONArray("shortcuts")
        if (shortcuts.length() == 0) {
            manager.removeAllDynamicShortcuts()
            return JSONObject()
                .put("state", "cleared")
                .put("published", JSONArray())
        }
        val maximum = runCatching { manager.maxShortcutCountPerActivity }
            .getOrDefault(4)
        if (shortcuts.length() > maximum) {
            throw DikcizAutomationRequestException(
                "validation_failed",
                "At most $maximum dynamic shortcuts per activity",
            )
        }
        val icon = Icon.createWithResource(
            context, R.mipmap.dikciz_launcher_icon,
        )
        val published = (0 until shortcuts.length()).map { index ->
            val entry = shortcuts.getJSONObject(index)
            val kind = entry.getString("kind")
            val intent = Intent(context, DikcizShortcutActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(DikcizShortcutActivity.EXTRA_KIND, kind)
            ShortcutInfo.Builder(context, entry.getString("id"))
                .setShortLabel(entry.getString("label"))
                .setLongLabel(entry.getString("label"))
                .setIcon(icon)
                .setIntent(intent)
                .setRank(index)
                .build()
        }
        val accepted = runCatching {
            manager.dynamicShortcuts = published
            true
        }.getOrDefault(false)
        if (!accepted) {
            throw DikcizAutomationRequestException(
                "bridge_target_unavailable",
                "Dynamic shortcuts were refused by Android",
            )
        }
        return JSONObject()
            .put("state", "published")
            .put(
                "published",
                JSONArray(published.map { it.id }),
            )
            .put("maxShortcutCountPerActivity", maximum)
            .put(
                "pinSupported",
                runCatching { manager.isRequestPinShortcutSupported }
                    .getOrDefault(false),
            )
    }

    // ---- Share -------------------------------------------------------------

    /**
     * Copy a caller-supplied URI into the outbox and return our
     * FileProvider URI. Sender grants are never forwarded; the
     * receiver gets a read grant on Frecency's own copy only.
     */
    // detekt: cleanup-rethrow - any copy failure deletes the reserved outbox target before propagating
    @Suppress("TooGenericExceptionCaught")
    internal fun copyToOutbox(
        context: Context,
        uriText: String,
    ): Triple<Uri, String, File> {
        // Resolve and validate the source before reserving quota.
        val mimeType: String
        val openInput: () -> java.io.InputStream?
        if (uriText.startsWith("content://", ignoreCase = true)) {
            val uri = Uri.parse(uriText)
            // B1: recheck both own packages against Android's
            // authority (userinfo/%40 spellings included),
            // whatever validation saw.
            if (DikcizBridges.isOwnAuthority(uri.authority)) {
                throw DikcizAutomationRequestException(
                    "validation_failed",
                    "content URIs from Frecency's own providers are refused",
                )
            }
            mimeType = context.contentResolver.getType(uri)
                ?.lowercase()?.substringBefore(';')?.trim()
                ?: "application/octet-stream"
            openInput = { context.contentResolver.openInputStream(uri) }
        } else {
            val file = File(uriText)
            val canonical = runCatching { file.canonicalFile }.getOrNull()
                ?: throw DikcizAutomationRequestException(
                    "validation_failed", "file path is invalid",
                )
            val sharedRoots = listOf("/sdcard", "/storage/emulated/0")
            if (sharedRoots.none {
                    canonical.path == it ||
                        canonical.path.startsWith("$it/")
                } || !canonical.isFile
            ) {
                throw DikcizAutomationRequestException(
                    "validation_failed",
                    "Only regular files under /sdcard can be shared",
                )
            }
            mimeType = context.contentResolver.getType(
                Uri.fromFile(canonical),
            ) ?: android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(canonical.extension.lowercase())
                ?: "application/octet-stream"
            openInput = { canonical.inputStream() }
        }
        if (!DikcizShareInbox.mimeAllowed(mimeType)) {
            throw DikcizAutomationRequestException(
                "share_mime_not_allowed",
                "Shared stream type $mimeType is not allowlisted",
            )
        }
        // Quota: sweep + cap + reservation are one atomic step
        // under the outbox lock, so concurrent copies cannot
        // spend the same remaining quota. Any failure deletes
        // the partial copy; the reservation always releases.
        val reservation = DikcizShareInbox.reserveOutbox(context)
            ?: throw DikcizAutomationRequestException(
                "share_outbox_quota",
                "Share outbox quota exceeded; retained copies expire in 24 h",
            )
        try {
            val input = openInput()
                ?: throw DikcizAutomationRequestException(
                    "share_stream_unreadable",
                    "Content URI could not be read by Frecency",
                )
            val bytes = input.use {
                DikcizShareInbox.copyBounded(
                    it, reservation.target, reservation.cap,
                )
            }
            if (bytes == null) {
                throw DikcizAutomationRequestException(
                    "share_stream_too_large",
                    "Shared stream exceeds the size cap",
                )
            }
            val providerUri = FileProvider.getUriForFile(
                context,
                context.packageName + ".sharefiles",
                reservation.target,
            )
            return Triple(providerUri, mimeType, reservation.target)
        } catch (exception: Exception) {
            reservation.target.delete()
            throw exception
        } finally {
            DikcizShareInbox.releaseOutbox(reservation)
        }
    }

    internal fun buildShareIntent(
        text: String?,
        subject: String?,
        streamUris: List<Uri>,
        mimeType: String,
    ): Intent {
        val intent = if (streamUris.size > 1) {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .putParcelableArrayListExtra(
                    Intent.EXTRA_STREAM, ArrayList(streamUris),
                )
        } else {
            Intent(Intent.ACTION_SEND).apply {
                streamUris.firstOrNull()?.let {
                    putExtra(Intent.EXTRA_STREAM, it)
                }
            }
        }
        intent.setType(mimeType)
        text?.let { intent.putExtra(Intent.EXTRA_TEXT, it) }
        subject?.let { intent.putExtra(Intent.EXTRA_SUBJECT, it) }
        if (streamUris.isNotEmpty()) {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // B4: FLAG_GRANT_READ_URI_PERMISSION only grants the
            // intent data URI and ClipData URIs; EXTRA_STREAM
            // alone grants nothing. Put every stream in ClipData
            // so the recipient can actually read the copies.
            val clipData = ClipData(
                "shared files",
                arrayOf(mimeType),
                ClipData.Item(streamUris.first()),
            )
            streamUris.drop(1).forEach { clipData.addItem(ClipData.Item(it)) }
            intent.clipData = clipData
        }
        return intent
    }

    /**
     * Chooser wrapper that keeps the stream grants: the chooser
     * intent itself needs the ClipData + grant flag for Android
     * to pass read access to the app the owner picks.
     */
    internal fun chooserIntent(intent: Intent, title: String): Intent {
        val chooser = Intent.createChooser(intent, title)
        intent.clipData?.let { chooser.clipData = it }
        if (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return chooser
    }

    /** Pure grant-coverage list for tests: every stream URI. */
    internal fun clipDataGrantUris(streamUris: List<String>): List<String> =
        streamUris.distinct()

    // detekt: cleanup-rethrow - any share failure deletes the copied streams before propagating
    @Suppress("TooGenericExceptionCaught")
    private fun shareSend(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        DikcizBridges.requireBridge(actor, DikcizBridges.BRIDGE_SHARE)
        val state = DikcizBridges.state()
        val text = request.optString("text").ifEmpty { null }
        val subject = request.optString("subject").ifEmpty { null }
        val uriTexts = request.optJSONArray("uris")?.let { array ->
            (0 until array.length()).map { array.getString(it) }
        }.orEmpty()
        val destinationId = request.optString("destinationId").ifEmpty { null }
        val targetPackage = request.optString("targetPackage").ifEmpty { null }
        val targetComponent =
            request.optString("targetComponent").ifEmpty { null }
        val owner = actor?.effective?.isOwner == true
        if ((targetPackage != null || targetComponent != null) && !owner) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Explicit share targets are owner-only; scoped callers " +
                    "use an allowlisted destinationId or the chooser",
            )
        }
        val destination = destinationId?.let { id ->
            state.shareDestinations.firstOrNull { it.id == id }
                ?: throw DikcizAutomationRequestException(
                    DikcizBridges.ERROR_NOT_ENROLLED,
                    "Share destination is not allowlisted",
                )
        }
        if (destination?.kind == "note") {
            throw DikcizAutomationRequestException(
                "validation_failed",
                "Note destination is for received shares; use shareInboxManage saveNote",
            )
        }
        if (destination?.kind == "muse") {
            if (uriTexts.isNotEmpty()) {
                throw DikcizAutomationRequestException(
                    "validation_failed",
                    "Muse destination accepts text only; streams need an app destination or chooser",
                )
            }
            val result = openMuse(
                context, "shareText", text,
                requireBridge = true, actor = actor,
            )
            return result.put("destinationId", destination.id)
        }
        // Partial cleanup: one try wraps copy + intent build +
        // destination verify/route + start, so a failure at any
        // step deletes copies already made for this share
        // instead of lingering as unsubmitted retained files.
        // (Verify/route used to sit between two separate trys;
        // a refused destination leaked its copies.)
        val copies = mutableListOf<Triple<Uri, String, File>>()
        try {
            uriTexts.forEach { copies += copyToOutbox(context, it) }
            val mimeType = request.optString("mimeType").ifEmpty { null }
                ?: copies.firstOrNull()?.second
                ?: "text/plain"
            val intent = buildShareIntent(
                text, subject, copies.map { it.first }, mimeType,
            )
            val routed = when {
                destination?.kind == "app" -> {
                    verifyAppDestination(context, destination)
                    destination.component?.let {
                        intent.component =
                            ComponentName.unflattenFromString(it)
                    } ?: intent.setPackage(destination.packageName)
                    "destination:" + destination.id
                }
                targetComponent != null -> {
                    intent.component =
                        ComponentName.unflattenFromString(targetComponent)
                    "component"
                }
                targetPackage != null -> {
                    intent.setPackage(targetPackage)
                    "package"
                }
                else -> "chooser"
            }
            val toStart = if (routed == "chooser") {
                chooserIntent(
                    intent,
                    request.optString("chooserTitle").ifEmpty { "Share" },
                )
            } else {
                intent
            }
            startActivity(context, toStart)
            return JSONObject()
                .put("state", "submitted")
                .put("routed", routed)
                .put("mimeType", mimeType)
                .put("streamCount", copies.size)
                .put(
                    "textDigest",
                    text?.let { DikcizBridges.sha256Hex(it) }
                        ?: JSONObject.NULL,
                )
        } catch (exception: Exception) {
            copies.forEach { it.third.delete() }
            throw exception
        }
    }

    /**
     * Packages whose share habits must not be learned or
     * surfaced: hidden + dont-learn. Null when config is
     * unreadable — callers fail closed (no training, no
     * suggestion) rather than guessing.
     */
    internal fun sharePairBlockedPackages(
        context: Context,
    ): Set<String>? = runCatching {
        val frecency = HomeConfigStore(context)
            .loadOrCreate().frecency
        frecency.hiddenPackages + frecency.dontLearnPackages
    }.getOrNull()

    internal fun shareRankingSource(
        item: DikcizShareInbox.Item,
    ): String = item.sourcePackage ?: item.source

    internal fun shareContentClass(
        item: DikcizShareInbox.Item,
    ): String = DikcizShareRanking.contentClass(
        mimeType = item.streams.firstOrNull()?.mimeType
            ?: item.mimeType,
        text = item.text,
        hasStreams = item.streams.isNotEmpty(),
    )

    /**
     * Rank eligible destinations for one item (0.55.0).
     * Ordering/suggestion only — never auto-forwards. A
     * blocked source or unreadable config yields configured
     * order with no why-labels; blocked target packages keep
     * their place but earn no pair score.
     */
    internal fun rankedShareDestinations(
        context: Context,
        item: DikcizShareInbox.Item,
        destinations: List<DikcizBridges.Destination>,
    ): List<Pair<DikcizBridges.Destination,
        DikcizShareRanking.RankedDestination>> =
        rankedShareDestinations(
            item, destinations,
            blocked = sharePairBlockedPackages(context),
            storedPairs = DikcizSharePairStore.read(context),
        )

    internal fun rankedShareDestinations(
        item: DikcizShareInbox.Item,
        destinations: List<DikcizBridges.Destination>,
        blocked: Set<String>?,
        storedPairs: List<DikcizShareRanking.Pair>,
    ): List<Pair<DikcizBridges.Destination,
        DikcizShareRanking.RankedDestination>> {
        val source = shareRankingSource(item)
        val pairs = if (blocked == null || source in blocked) {
            emptyList()
        } else {
            val blockedTargetIds = destinations
                .filter {
                    it.packageName != null &&
                        it.packageName in blocked
                }
                .map { it.id }.toSet()
            storedPairs.filter { it.targetId !in blockedTargetIds }
        }
        val ranked = DikcizShareRanking.rankDestinations(
            destinationIds = destinations.map { it.id },
            pairs = pairs,
            source = source,
            contentClass = shareContentClass(item),
            nowMilliseconds = System.currentTimeMillis(),
        )
        val byId = destinations.associateBy { it.id }
        return ranked.mapNotNull { entry ->
            byId[entry.targetId]?.let { it to entry }
        }
    }

    /**
     * Train share pair ranking from the owner's own share
     * sheet tap. Auto-forward and MCP/agent forwards never
     * call this (not owner choice / feedback loop).
     */
    internal fun recordSharePairChoice(
        context: Context,
        item: DikcizShareInbox.Item,
        destination: DikcizBridges.Destination,
    ) {
        val blocked = sharePairBlockedPackages(context) ?: return
        val source = shareRankingSource(item)
        if (source in blocked) return
        if (destination.packageName != null &&
            destination.packageName in blocked
        ) {
            return
        }
        DikcizSharePairStore.record(
            context, source, shareContentClass(item),
            destination.id,
        )
    }

    private fun shareInboxList(context: Context): JSONObject {
        val now = System.currentTimeMillis()
        val items = DikcizShareInbox.items(context)
            .filterNot { it.expired(now) }
        val destinations = DikcizBridges.state().shareDestinations
        val blocked = sharePairBlockedPackages(context)
        val storedPairs = DikcizSharePairStore.read(context)
        return JSONObject()
            .put(
                "items",
                JSONArray(items.map { item ->
                    // Suggestion only: destination id + why,
                    // never pair counts or the source package.
                    val eligible = destinations.filter {
                        !(it.kind == "muse" &&
                            item.streams.isNotEmpty()) &&
                            !(it.kind == "note" && item.text == null)
                    }
                    val top = rankedShareDestinations(
                        item, eligible, blocked, storedPairs,
                    ).firstOrNull()
                    DikcizShareInbox.toJson(item, includeText = true)
                        .put(
                            "suggestedDestinationId",
                            top?.takeIf { it.second.why != null }
                                ?.first?.id ?: JSONObject.NULL,
                        )
                        .put(
                            "suggestionWhy",
                            top?.second?.why ?: JSONObject.NULL,
                        )
                }),
            )
            .put("count", items.size)
            .put(
                "destinations",
                JSONArray(
                    DikcizBridges.state().shareDestinations.map {
                        it.toJson()
                    },
                ),
            )
    }

    private fun shareInboxManage(
        context: Context,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val id = request.getString("id")
        val action = request.getString("action")
        val item = DikcizShareInbox.items(context)
            .firstOrNull { it.id == id }
            ?: throw DikcizAutomationRequestException(
                "share_item_not_found", "Share inbox item not found",
            )
        if (item.expired(System.currentTimeMillis())) {
            DikcizShareInbox.remove(context, id)
            throw DikcizAutomationRequestException(
                "share_item_expired", "Share inbox item expired and was deleted",
            )
        }
        return when (action) {
            "discard" -> {
                DikcizShareInbox.remove(context, id)
                JSONObject().put("state", "discarded").put("id", id)
            }
            "saveNote" -> {
                val text = item.text
                    ?: throw DikcizAutomationRequestException(
                        "validation_failed",
                        "Only text shares can be saved as notes",
                    )
                saveShareNote(context, item, text)
                DikcizShareInbox.remove(context, id)
                JSONObject()
                    .put("state", "saved")
                    .put("id", id)
                    .put("collection", "share-inbox")
            }
            else -> forwardShareItem(context, item, request, actor)
        }
    }

    internal fun saveShareNote(
        context: Context,
        item: DikcizShareInbox.Item,
        text: String,
    ) {
        val logger = DikcizLogger(
            "share-inbox", HomeConfigStore(context).logDirectory,
        )
        val command = DikcizAutomationCommand(
            type = DikcizSearch.TYPE_INDEX,
            request = JSONObject()
                .put("action", "upsert")
                .put("collection", "share-inbox")
                .put(
                    "documents",
                    JSONArray().put(
                        JSONObject()
                            .put("id", item.id)
                            .put(
                                "title",
                                item.subject ?: "Shared note",
                            )
                            .put("text", text.take(8192)),
                    ),
                ),
            actor = DikcizActor.ownerUi("shareInbox"),
        )
        DikcizSearch.get(context, logger).execute(command)
    }

    private fun forwardShareItem(
        context: Context,
        item: DikcizShareInbox.Item,
        request: JSONObject,
        actor: DikcizActor?,
    ): JSONObject {
        val state = DikcizBridges.state()
        val destinationId = request.optString("destinationId").ifEmpty { null }
            ?: throw DikcizAutomationRequestException(
                "validation_failed", "forward requires destinationId",
            )
        val destination = state.shareDestinations
            .firstOrNull { it.id == destinationId }
            ?: throw DikcizAutomationRequestException(
                DikcizBridges.ERROR_NOT_ENROLLED,
                "Share destination is not allowlisted",
            )
        val result = routeShareItem(context, item, destination, actor = actor)
        DikcizShareInbox.remove(context, item.id)
        return result.put("id", item.id)
    }

    /**
     * Route one inbox item to an allowlisted destination. Used by
     * owner manage, the share activity owner choice, and
     * text-only auto-forward. Streams re-share Frecency's copy.
     */
    // detekt: cleanup-rethrow - any routing failure deletes the copied streams before propagating
    @Suppress("TooGenericExceptionCaught")
    fun routeShareItem(
        context: Context,
        item: DikcizShareInbox.Item,
        destination: DikcizBridges.Destination,
        actor: DikcizActor?,
    ): JSONObject {
        return when (destination.kind) {
            "note" -> {
                val text = item.text
                    ?: throw DikcizAutomationRequestException(
                        "validation_failed",
                        "Only text shares can be saved as notes",
                    )
                saveShareNote(context, item, text)
                JSONObject()
                    .put("state", "saved")
                    .put("destinationId", destination.id)
            }
            "muse" -> {
                if (item.streams.isNotEmpty()) {
                    throw DikcizAutomationRequestException(
                        "validation_failed",
                        "Muse destination accepts text only",
                    )
                }
                openMuse(
                    context, "shareText", item.text,
                    requireBridge = true,
                    actor = actor ?: DikcizActor.ownerUi("shareInbox"),
                ).put("destinationId", destination.id)
            }
            else -> {
                // Forwarding is share-bridge surface: a disabled
                // bridge or suspended lineage forwards nothing,
                // whoever asks.
                DikcizBridges.requireBridge(
                    actor ?: DikcizActor.ownerUi("shareInbox"),
                    DikcizBridges.BRIDGE_SHARE,
                )
                // B4: copy streams into the retained outbox and
                // grant those copies. The inbox item may be
                // removed on submit, but the forwarded copy stays
                // readable for the share TTL. Partial cleanup: a
                // failed copy or submit deletes copies already
                // made for this forward.
                val copies = mutableListOf<Pair<Uri, File>>()
                try {
                    item.streams.forEach { stream ->
                        copies += copyInboxStreamToOutbox(context, stream)
                    }
                    val mimeType = item.streams.firstOrNull()?.mimeType
                        ?: item.mimeType
                    val intent = buildShareIntent(
                        item.text, item.subject,
                        copies.map { it.first }, mimeType,
                    )
                    if (destination.kind == "app") {
                        verifyAppDestination(context, destination)
                        destination.component?.let {
                            intent.component =
                                ComponentName.unflattenFromString(it)
                        } ?: intent.setPackage(destination.packageName)
                        startActivity(context, intent)
                    } else {
                        startActivity(
                            context,
                            chooserIntent(intent, destination.label),
                        )
                    }
                } catch (exception: Exception) {
                    copies.forEach { it.second.delete() }
                    throw exception
                }
                JSONObject()
                    .put("state", "submitted")
                    .put("destinationId", destination.id)
                    .put("streamCount", copies.size)
                    .put("retainedHours", 24)
            }
        }
    }

    /**
     * Copy one inbox stream into the outbox under quota and
     * return its FileProvider URI. The copy is retained for the
     * share TTL (swept by DikcizShareInbox.sweepOutbox).
     */
    // detekt: cleanup-rethrow - any copy failure deletes the reserved outbox target before propagating
    @Suppress("TooGenericExceptionCaught")
    internal fun copyInboxStreamToOutbox(
        context: Context,
        stream: DikcizShareInbox.StreamItem,
    ): Pair<Uri, File> {
        // Reserve exactly the known stream size under the outbox
        // lock; a cap below it means quota is exhausted.
        val reservation = DikcizShareInbox.reserveOutbox(
            context, maximumBytes = stream.bytes,
        )
        if (reservation == null || reservation.cap < stream.bytes) {
            reservation?.let { DikcizShareInbox.releaseOutbox(it) }
            throw DikcizAutomationRequestException(
                "share_outbox_quota",
                "Share outbox quota exceeded; retained copies expire in 24 h",
            )
        }
        try {
            val source = File(
                DikcizShareInbox.directory(context), stream.fileName,
            )
            val bytes = source.inputStream().use { input ->
                DikcizShareInbox.copyBounded(
                    input, reservation.target, reservation.cap,
                )
            }
            if (bytes == null) {
                throw DikcizAutomationRequestException(
                    "share_stream_too_large",
                    "Shared stream exceeds the size cap",
                )
            }
            val providerUri = FileProvider.getUriForFile(
                context,
                context.packageName + ".sharefiles",
                reservation.target,
            )
            return providerUri to reservation.target
        } catch (exception: Exception) {
            reservation.target.delete()
            throw exception
        } finally {
            DikcizShareInbox.releaseOutbox(reservation)
        }
    }

    // ---- intentTyped ---------------------------------------------------------

    private fun intentTyped(context: Context, request: JSONObject): JSONObject {
        val kind = request.getString("kind")
        val component = ComponentName.unflattenFromString(
            request.getString("component"),
        ) ?: DikcizNativeCommands.invalid("component is invalid")
        if (component.packageName == context.packageName) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "intentTyped cannot target Frecency's own components",
            )
        }
        val exported = runCatching {
            if (kind == "activity") {
                context.packageManager.getActivityInfo(component, 0).exported
            } else {
                context.packageManager.getReceiverInfo(component, 0).exported
            }
        }.getOrNull() ?: throw DikcizAutomationRequestException(
            "bridge_target_unavailable",
            "Target component not found",
        )
        if (!exported) {
            throw DikcizAutomationRequestException(
                DikcizActorPipeline.ERROR_DENIED,
                "Target component is not exported",
            )
        }
        val intent = Intent(request.getString("action"))
            .setComponent(component)
        request.optString("dataUri").ifEmpty { null }?.let { data ->
            val mime = request.optString("mimeType").ifEmpty { null }
            if (mime != null) {
                intent.setDataAndType(Uri.parse(data), mime)
            } else {
                intent.data = Uri.parse(data)
            }
        } ?: request.optString("mimeType").ifEmpty { null }?.let {
            intent.setType(it)
        }
        request.optJSONObject("extras")?.let { extras ->
            extras.keys().forEach { key ->
                when (val value = extras.opt(key)) {
                    is String -> intent.putExtra(key, value)
                    is Boolean -> intent.putExtra(key, value)
                    is Int -> intent.putExtra(key, value)
                    is Long -> intent.putExtra(key, value)
                    is Double -> intent.putExtra(key, value)
                    is JSONArray -> intent.putExtra(
                        key,
                        Array(value.length()) { value.getString(it) },
                    )
                }
            }
        }
        var flags = 0
        request.optJSONArray("flags")?.let { array ->
            for (index in 0 until array.length()) {
                flags = flags or when (array.getString(index)) {
                    "newTask" -> Intent.FLAG_ACTIVITY_NEW_TASK
                    "clearTop" -> Intent.FLAG_ACTIVITY_CLEAR_TOP
                    else -> Intent.FLAG_ACTIVITY_SINGLE_TOP
                }
            }
        }
        // URI grants are never forwarded, whatever the caller asked.
        flags = flags and Intent.FLAG_GRANT_READ_URI_PERMISSION.inv()
        flags = flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION.inv()
        intent.addFlags(flags)
        if (kind == "activity") {
            startActivity(context, intent)
        } else {
            context.sendBroadcast(intent)
        }
        return JSONObject()
            .put("state", "submitted")
            .put("kind", kind)
            .put("component", component.flattenToString())
    }

    const val ACTION_TERMUX_RESULT =
        "eu.psyb0t.dikciz.launcher.TERMUX_RESULT"
    const val EXTRA_RUN_ID = "eu.psyb0t.dikciz.launcher.RUN_ID"
    const val EXTRA_RUN_TOKEN = "eu.psyb0t.dikciz.launcher.RUN_TOKEN"
}
