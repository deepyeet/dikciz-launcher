package org.fossify.home.dikciz

import org.fossify.home.dikciz.DikcizAutomationControlPlane.Companion.KEY_ACTION
import org.fossify.home.dikciz.DikcizAutomationControlPlane.Companion.KEY_REQUEST_ID
import org.fossify.home.dikciz.DikcizAutomationControlPlane.Companion.KEY_TYPE
import org.fossify.home.dikciz.DikcizRemoteAccessAuth.Companion.KEY_ENABLED
import org.json.JSONArray
import org.json.JSONObject

/** Verified access travels outside request JSON and is checked again at execution. */
internal class DikcizRemoteAccess(
    val id: String,
    val name: String,
    val permissions: Set<String>,
    val rules: DikcizTokenRules = DikcizTokenRules(),
    /** Aggregate subtree rate cap from the nearest finite ancestor (R3). */
    val aggregateRequestsPerMinute: Int = 0,
    /** Token ids sharing the aggregate cap: subtree of nearest finite ancestor. */
    val aggregateTokenIds: Set<String> = emptySet(),
    /** Token creation time; bridge dormant-grant epochs compare to it (R4). */
    val createdAt: Long = 0,
    private val current: () -> Boolean,
) {
    val isOwner: Boolean get() = DikcizRemotePolicy.OWNER in permissions
    fun isCurrent(): Boolean = current()
    fun requireCurrent() {
        if (!isCurrent()) throw DikcizAutomationRequestException(DikcizRemoteAccessAuth.ERROR_AUTH_REQUIRED, "Remote credential was changed, disabled or revoked")
    }
    fun requireCommand(type: String, request: JSONObject? = null) {
        requireCurrent()
        if (!DikcizRemotePolicy.permits(this, type, request) || !rules.permits(type, request)) {
            throw DikcizAutomationRequestException(DikcizRemotePolicy.ERROR_DENIED, "This token does not grant access to this operation. Read remoteAccessInfo for grants and exact SMS address restrictions.")
        }
    }
    fun toJson() = rules.write(JSONObject().put(DikcizRemotePolicy.KEY_ID, id).put(DikcizRemotePolicy.KEY_NAME, name).put("owner", isOwner)
        .put(DikcizRemotePolicy.KEY_PERMISSIONS, JSONArray(permissions.sorted())))
}

internal object DikcizRemotePolicy {
    const val OWNER = "owner"
    const val PERMISSION_SMS_READ = "sms.read"
    const val PERMISSION_SMS_SEND = "sms.send"
    const val PERMISSION_SIM_READ = "sim.read"
    const val PERMISSION_CONTACTS_READ = "contacts.read"
    const val PERMISSION_CONTACTS_WRITE = "contacts.write"
    const val PERMISSION_CALENDAR_READ = "calendar.read"
    const val PERMISSION_CALENDAR_WRITE = "calendar.write"
    const val PERMISSION_CALLS_READ = "calls.read"
    const val PERMISSION_CALLS_CONTROL = "calls.control"
    const val PERMISSION_SENSORS_READ = "sensors.read"
    const val PERMISSION_SCREEN_CAPTURE = "screen.capture"
    const val PERMISSION_UI_READ = "ui.read"
    const val PERMISSION_APPS_READ = "apps.read"
    const val PERMISSION_APPS_LAUNCH = "apps.launch"
    const val PERMISSION_DEVICE_READ = "device.read"
    const val PERMISSION_DEVICE_CONTROL = "device.control"
    const val PERMISSION_LOCATION_READ = "location.read"
    const val PERMISSION_NOTIFICATIONS_READ = "notifications.read"
    const val PERMISSION_NOTIFICATIONS_CONTROL = "notifications.control"
    const val PERMISSION_MEDIA_READ = "media.read"
    const val PERMISSION_FILES_READ = "files.read"
    const val PERMISSION_LOGS_READ = "logs.read"
    const val PERMISSION_EVENTS_READ = "events.read"
    const val PERMISSION_SEARCH_WRITE = "search.write"
    const val PERMISSION_SPEECH_OUTPUT = "speech.output"
    const val PERMISSION_BLUETOOTH_READ = "bluetooth.read"
    const val PERMISSION_WIFI_READ = "wifi.read"
    const val PERMISSION_USB_READ = "usb.read"
    const val PERMISSION_NFC_READ = "nfc.read"
    const val PERMISSION_LAUNCHER_READ = "launcher.read"
    const val PERMISSION_LAUNCHER_EDIT = "launcher.edit"
    const val PERMISSION_LAUNCHER_SAFE_MODE = "launcher.safeMode"
    const val PERMISSION_LAUNCHER_READ_V2 = "launcher.read.v2"
    const val PERMISSION_LAUNCHER_EDIT_V2 = "launcher.edit.v2"
    // T2 bundles are new IDs (G1): existing holders gain nothing.
    const val PERMISSION_LAUNCHER_EDIT_V3 = "launcher.edit.v3"
    const val PERMISSION_APPS_READ_V2 = "apps.read.v2"
    const val PERMISSION_EVENTS_READ_V2 = "events.read.v2"
    const val PERMISSION_AGENT_CARDS_POST = "agentCards.post"
    // T3 bundles are new IDs (G1): existing holders gain nothing.
    // frecencyGet reveals pins/boosts/exclusions/hidden, so it never
    // joins launcher.read/v2; explain/analytics are usage-derived
    // behaviour data, so they never join apps.read/v2.
    const val PERMISSION_LAUNCHER_READ_V3 = "launcher.read.v3"
    const val PERMISSION_LAUNCHER_EDIT_V4 = "launcher.edit.v4"
    const val PERMISSION_APPS_READ_V3 = "apps.read.v3"
    // T4 bundles are new IDs (G1): existing holders gain nothing.
    // Search execution/query and DND set are explicit-grant only:
    // query can reach contacts/files, execute launches intents, and
    // DND set changes interruption state device-wide.
    const val PERMISSION_LAUNCHER_READ_V4 = "launcher.read.v4"
    const val PERMISSION_LAUNCHER_EDIT_V5 = "launcher.edit.v5"
    const val PERMISSION_DEVICE_READ_V2 = "device.read.v2"
    const val PERMISSION_EVENTS_READ_V3 = "events.read.v3"
    // T6 bundles are new IDs (G1): existing holders gain nothing.
    // Bridge run/send/open commands (termuxRun, taskerRun,
    // museOpen, shareSend, intentTyped, roleRequest, shortcutPin)
    // are explicit-grant only: they execute code, run arbitrary
    // automation, or exfiltrate-shaped share to other apps.
    const val PERMISSION_APPS_READ_V4 = "apps.read.v4"
    const val PERMISSION_APPS_LAUNCH_V2 = "apps.launch.v2"
    // T7 bundle is a new ID (G1): existing holders gain nothing.
    // privileged.read covers Shizuku status and enrolled-target
    // state reads only. Privileged writes (app state, permission,
    // app-ops, role, setting), accessibility gesture/global
    // actions, the important-notifications projection and media
    // control are explicit per-operation selector grants only:
    // there is deliberately no privileged write bundle, and
    // ui.control / notifications.* / media.read are unchanged and
    // do not include the new tools.
    const val PERMISSION_PRIVILEGED_READ = "privileged.read"
    // T8 bundles are new IDs (G1): existing holders gain nothing.
    // files.read.v2 is the indexed-file metadata surface (status +
    // search collection=files only); files.read and search.read do
    // not include it, and it does not include owner collections.
    // sensors.read.v2 adds sensor-trigger status to sensors.read.
    // Data projections and file-index rebuild are explicit-grant
    // only; data-surface administration is owner-only.
    const val PERMISSION_FILES_READ_V2 = "files.read.v2"
    const val PERMISSION_SENSORS_READ_V2 = "sensors.read.v2"
    const val PERMISSION_PLAYBOOKS_READ = "playbooks.read"
    // T10 bundle is a new ID (G1): existing holders gain nothing.
    // lifecycle.read covers health/status/watch/sync-status reads
    // only. Update check (egress), NAS backup, sync publish/apply,
    // listener heal and token lifecycle are explicit-grant only;
    // lifecycle administration is owner-only.
    const val PERMISSION_LIFECYCLE_READ = "lifecycle.read"
    // Settings/diagnostics bundles are new IDs (G1): existing
    // holders gain nothing. Sensitive settings rows (limitsSet,
    // controlPortsSet, tsnetSet, scriptAuthorityManage) and
    // scriptManage are in no bundle.
    const val PERMISSION_LAUNCHER_READ_V5 = "launcher.read.v5"
    const val PERMISSION_LAUNCHER_EDIT_V6 = "launcher.edit.v6"
    const val PERMISSION_DIAGNOSTICS_READ = "diagnostics.read"
    const val ACTION_CATALOG = "catalog"
    const val ACTION_LIST = "list"
    const val ACTION_CREATE = "create"
    const val ACTION_UPDATE = "update"
    const val ACTION_REVOKE = "revoke"
    const val ACTION_ROTATE = "rotate"
    const val KEY_ID = "id"
    const val KEY_NAME = "name"
    const val KEY_PERMISSIONS = "permissions"
    const val KEY_TOKEN = "token"
    const val KEY_TOKENS = "tokens"
    const val KEY_DIGEST = "digest"
    const val KEY_CREATED_AT = "createdAt"
    const val ERROR_DENIED = "remote_permission_denied"
    const val TYPE_INFO = "remoteAccessInfo"
    const val TYPE_TOKENS = "remoteTokens"
    const val SCOPED_TOOLS_COLLECTION = "tools@scoped"
    private const val TOOLS_COLLECTION = "tools"
    private const val DOCS_COLLECTION = "docs"
    const val UI_CONTROL = "ui.control"
    const val SEARCH_READ = "search.read"
    const val MAXIMUM_NAME_CHARACTERS = 80
    const val ID_CHARACTERS = 16
    private val ID_PATTERN = Regex("[a-f0-9]{16}")

    data class Grant(val id: String, val title: String, val description: String, val tools: Set<String>)
    private fun grant(id: String, title: String, description: String, vararg tools: String) =
        Grant(id, title, description, tools.toSet())
    private val BASE_GRANTS = listOf(
        grant(OWNER, "Full owner access", "All operations, including shell, SDK, scripting, configuration, installation and access-token administration."),
        grant(PERMISSION_SMS_READ, "Read SMS", "Read SMS history and sender/message data through the SMS provider."),
        grant(PERMISSION_SMS_SEND, "Send SMS", "Send tracked SMS, read send receipts and select a SIM. Does not grant SMS history access.", "dikciz_sms_send", "dikciz_sms_status", "dikciz_sim_list"),
        grant(PERMISSION_SIM_READ, "Read SIMs and own numbers", "Read SIM subscriptions and own phone numbers when Android permits.", "dikciz_sim_list"),
        grant(PERMISSION_CONTACTS_READ, "Read contacts", "Read contacts, phone numbers, email addresses and contact data."),
        grant(PERMISSION_CONTACTS_WRITE, "Edit contacts", "Create, change or delete contact records. Does not grant contact reads."),
        grant(PERMISSION_CALENDAR_READ, "Read calendars", "Read calendars, agenda entries and reminders."),
        grant(PERMISSION_CALENDAR_WRITE, "Edit calendars", "Create, change or delete calendar records."),
        grant(PERMISSION_CALLS_READ, "Read calls", "Read call history and current call state."),
        grant(PERMISSION_CALLS_CONTROL, "Control calls", "Read state and place, answer or end calls."),
        grant(PERMISSION_SENSORS_READ, "Read sensors", "Read sensor inventory and bounded live samples.", "dikciz_sensor_readings"),
        grant(PERMISSION_SCREEN_CAPTURE, "Capture screenshots", "Read screenshots of the launcher and other visible apps.", "dikciz_screenshot", "dikciz_display_screenshot"),
        grant(PERMISSION_UI_READ, "Read UI components", "Read visible launcher and Accessibility structures, text and semantic IDs.", "dikciz_snapshot", "dikciz_ui_dump", "dikciz_accessibility_snapshot", "dikciz_find", "dikciz_wait_for"),
        grant(UI_CONTROL, "Read and control other apps", "Broad UI authority, including actions such as messaging inside other apps. Does not permit changing Frecency itself.", "dikciz_snapshot", "dikciz_ui_dump", "dikciz_accessibility_snapshot", "dikciz_find", "dikciz_wait_for", "dikciz_accessibility_action"),
        grant(PERMISSION_APPS_READ, "Read installed apps", "Read launchable apps, icons and package metadata.", "dikciz_app_catalogue", "dikciz_app_icon", "dikciz_package_info"),
        grant(PERMISSION_APPS_LAUNCH, "Open apps", "Read app metadata, open apps and show their Android app-info screen.", "dikciz_app_catalogue", "dikciz_app_icon", "dikciz_package_info", "dikciz_launch_app"),
        grant(PERMISSION_DEVICE_READ, "Read device measurements", "Read battery, memory/storage, audio and camera inventories and device state.", "dikciz_device_state", "dikciz_audio_devices", "dikciz_camera_list", "dikciz_camera_capabilities"),
        grant(PERMISSION_DEVICE_CONTROL, "Control device settings", "Control torch, vibration, brightness, rotation and screen timeout.", "dikciz_torch_control", "dikciz_vibration_control", "dikciz_system_setting"),
        grant(PERMISSION_LOCATION_READ, "Read location", "Read permitted fixes, geocoding and satellite observations.", "dikciz_location_get", "dikciz_geocode", "dikciz_gnss_status"),
        grant(PERMISSION_NOTIFICATIONS_READ, "Read notifications", "Read notification contents and action metadata.", "dikciz_notifications_list"),
        grant(PERMISSION_NOTIFICATIONS_CONTROL, "Act on notifications", "Read notifications, dismiss, snooze and send inline replies, which can send messages.", "dikciz_notifications_list", "dikciz_notification_manage"),
        grant(PERMISSION_MEDIA_READ, "Read media", "Read media provider metadata and active media sessions.", "dikciz_media_sessions_list"),
        grant(PERMISSION_FILES_READ, "Read files", "Read and search all files Frecency can access, excluding protected credentials.", "dikciz_file_list", "dikciz_file_read"),
        grant(PERMISSION_LOGS_READ, "Read script logs", "Read the sanitized script-log snapshot, which may contain script data.", "dikciz_script_logs"),
        grant(PERMISSION_EVENTS_READ, "Read legacy automation events", "Read dispatched event history and live launcher broadcasts from the legacy grant epoch, including payloads from every permitted Android source. Does not include T2 change-feed types (configChanged, appLaunched, agentCardPosted, agentCardAction) live or in the journal; those need events.read.v2. Holding both epochs reads the full journal.", "dikciz_event_journal_status", "dikciz_event_journal_read"),
        grant(SEARCH_READ, "Read owner search collections", "Read explicitly indexed owner text in every custom search collection."),
        grant(PERMISSION_SEARCH_WRITE, "Edit owner search collections", "Upsert, remove or clear custom indexes. Built-in documentation and tools remain protected.", "dikciz_search_index"),
        grant(PERMISSION_SPEECH_OUTPUT, "Speak text", "Speak text, list TTS voices and stop speech output.", "dikciz_speech_speak", "dikciz_speech_voices", "dikciz_speech_stop"),
        grant(PERMISSION_BLUETOOTH_READ, "Read Bluetooth devices", "Read paired devices and perform bounded nearby-device scans.", "dikciz_bluetooth_devices", "dikciz_bluetooth_scan"),
        grant(PERMISSION_WIFI_READ, "Read Wi-Fi networks", "Read cached Wi-Fi networks and request a bounded fresh scan.", "dikciz_wifi_scan_results", "dikciz_wifi_scan"),
        grant(PERMISSION_USB_READ, "Read USB inventory", "Read attached USB device and interface metadata.", "dikciz_usb_devices"),
        grant(PERMISSION_NFC_READ, "Read NFC tags", "Read NFC status and bounded presented-tag data. No writes or raw transactions.", "dikciz_nfc_status", "dikciz_nfc_read"),
        grant(PERMISSION_LAUNCHER_READ, "Read launcher structure", "Read the page map, individual widgets, the launcher catalogue (widget packages, themes, fonts, wallpapers), the Android provider-widget catalogue and the app catalogue, and dry-run validate a configuration document. Does not read the full configuration document, screenshots or the semantic UI tree.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate"),
        grant(PERMISSION_LAUNCHER_EDIT, "Edit launcher structure", "Everything launcher.read permits, plus page management (create, delete, rename, move, lock, set home), widget management (delete, patch, save HTML widgets to the library), adding/moving/resizing widgets, grid changes, page selection, theme application and provider-widget add/reconfigure. Provider add may ask the phone owner to approve binding or configuration. Does not permit configuration replace/seed/reset, tap or other UI injection, shell, app uninstall or other app actions, restart or safe-mode entry; those need their own explicit grants.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate",
            "dikciz_page_manage", "dikciz_widget_manage", "dikciz_theme_apply", "dikciz_provider_manage",
            "dikciz_add_widget", "dikciz_grid_set", "dikciz_widget_move", "dikciz_widget_resize", "dikciz_select_page"),
        grant(PERMISSION_LAUNCHER_READ_V2, "Read launcher structure and chrome", "Everything launcher.read permits, plus reading the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with dikciz_chrome_get. The chrome read returns configuration only, never the dock app list or usage data. launcher.read itself is unchanged and does not include the chrome read.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate", "dikciz_chrome_get"),
        grant(PERMISSION_LAUNCHER_EDIT_V2, "Edit launcher structure and chrome", "Everything launcher.edit permits, plus reading and setting the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with dikciz_chrome_get and dikciz_chrome_set. launcher.edit itself is unchanged and does not include chrome access; those need this bundle or the explicit command.chromeGet and command.chromeSet grants.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate",
            "dikciz_page_manage", "dikciz_widget_manage", "dikciz_theme_apply", "dikciz_provider_manage",
            "dikciz_add_widget", "dikciz_grid_set", "dikciz_widget_move", "dikciz_widget_resize", "dikciz_select_page",
            "dikciz_chrome_get", "dikciz_chrome_set"),
        grant(PERMISSION_LAUNCHER_EDIT_V3, "Edit launcher structure with atomic layout batches", "Everything launcher.edit.v2 permits, plus atomic layout batches with dikciz_layout_apply (mandatory revision CAS, dry-run diff, undo journal). Each batch operation is re-checked against its own command grant at execution, so this bundle is the documented superset that makes batches usable. launcher.edit and launcher.edit.v2 are unchanged and do not include layout batches.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate",
            "dikciz_page_manage", "dikciz_widget_manage", "dikciz_theme_apply", "dikciz_provider_manage",
            "dikciz_add_widget", "dikciz_grid_set", "dikciz_widget_move", "dikciz_widget_resize", "dikciz_select_page",
            "dikciz_chrome_get", "dikciz_chrome_set", "dikciz_layout_apply"),
        grant(PERMISSION_APPS_READ_V2, "Read installed apps and intent catalogue", "Everything apps.read permits, plus the read-only intent catalogue of exported activities, deep links and shortcuts with dikciz_intent_catalogue. The catalogue is discovery data only; launching arbitrary exported activities is not granted. apps.read itself is unchanged.",
            "dikciz_app_catalogue", "dikciz_app_icon", "dikciz_package_info", "dikciz_intent_catalogue"),
        grant(PERMISSION_EVENTS_READ_V2, "Read the change feed", "Read the durable change feed through named consumers: journal status, journal read, consumer read, ack, list and forget, restricted to journal-always metadata event types (configChanged, packageChanged, appLaunched, agentCardPosted, agentCardAction). Payloads carry revisions, counts, package names and card ids only, never config or card content. events.read is the legacy epoch and never receives the new feed types; holding both epochs reads the full journal. Consumers are actor-namespaced.",
            "dikciz_event_journal_status", "dikciz_event_journal_read", "dikciz_event_consumer_read",
            "dikciz_event_consumer_ack", "dikciz_event_consumers_list", "dikciz_event_consumer_forget"),
        grant(PERMISSION_AGENT_CARDS_POST, "Post proactive agent cards", "Post, list and manage your own structured home cards with dikciz_agent_card_post, dikciz_agent_cards_list and dikciz_agent_card_manage. Cards are bounded plain-text data with allowlisted actions, subject to owner quiet-hours, priority, expiry and anti-spam policy. Other actors cards and the card policy are not included.",
            "dikciz_agent_card_post", "dikciz_agent_cards_list", "dikciz_agent_card_manage"),
        grant(PERMISSION_LAUNCHER_READ_V3, "Read launcher structure, chrome and frecency config", "Everything launcher.read.v2 permits, plus reading the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with dikciz_frecency_get. Hidden-app existence is sensitive: launcher.read and launcher.read.v2 do not include it.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate", "dikciz_chrome_get", "dikciz_frecency_get"),
        grant(PERMISSION_LAUNCHER_EDIT_V4, "Edit launcher structure, chrome, layout batches and frecency", "Everything launcher.edit.v3 permits, plus reading and updating the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with dikciz_frecency_get and dikciz_frecency_update. launcher.edit, launcher.edit.v2 and launcher.edit.v3 are unchanged and do not include frecency access.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate",
            "dikciz_page_manage", "dikciz_widget_manage", "dikciz_theme_apply", "dikciz_provider_manage",
            "dikciz_add_widget", "dikciz_grid_set", "dikciz_widget_move", "dikciz_widget_resize", "dikciz_select_page",
            "dikciz_chrome_get", "dikciz_chrome_set", "dikciz_layout_apply",
            "dikciz_frecency_get", "dikciz_frecency_update"),
        grant(PERMISSION_APPS_READ_V3, "Read installed apps, intent catalogue, frecency explain and usage analytics", "Everything apps.read.v2 permits, plus per-app frecency score breakdowns with dikciz_frecency_explain, aggregate usage analytics with dikciz_usage_analytics, app catalogue sort=frecency, and catalogue/explain/analytics includeHidden. Usage-derived behaviour data and hidden-app existence are sensitive: apps.read and apps.read.v2 do not include them. Analytics are aggregates only; no raw usage events are returned.",
            "dikciz_app_catalogue", "dikciz_app_icon", "dikciz_package_info", "dikciz_intent_catalogue",
            "dikciz_frecency_explain", "dikciz_usage_analytics"),
        grant(PERMISSION_LAUNCHER_READ_V4, "Read launcher structure, chrome, frecency, gestures, search providers, profiles and context modes", "Everything launcher.read.v3 permits, plus reading gesture mappings, the search provider registry (provider kinds, order, privacy classes and custom action titles; file roots and the web template are redacted for bundle holders), layout profiles and context modes (trigger kinds only; SSID and location values are redacted for bundle holders). Search query/execute are not included.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate", "dikciz_chrome_get", "dikciz_frecency_get",
            "dikciz_gestures_get", "dikciz_search_providers_get", "dikciz_profiles_list", "dikciz_context_modes_get"),
        grant(PERMISSION_LAUNCHER_EDIT_V5, "Edit launcher structure, gestures, search providers, profiles and context modes", "Everything launcher.edit.v4 permits, plus reading and updating gesture mappings, the search provider registry, layout profiles (including switching) and context modes (including manual activation). This bundle does not reach DND or search execution: pinning a mode DND portion, authoring a toggleDnd gesture and applying a mode DND portion additionally need explicit command.dndSet, and writing custom search actions, file roots or the web template additionally needs explicit command.searchProvidersUpdate plus command.searchProviderExecute. DND set and search query/execute are not included. launcher.edit through launcher.edit.v4 are unchanged.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue", "dikciz_app_catalogue", "dikciz_config_validate",
            "dikciz_page_manage", "dikciz_widget_manage", "dikciz_theme_apply", "dikciz_provider_manage",
            "dikciz_add_widget", "dikciz_grid_set", "dikciz_widget_move", "dikciz_widget_resize", "dikciz_select_page",
            "dikciz_chrome_get", "dikciz_chrome_set", "dikciz_layout_apply",
            "dikciz_frecency_get", "dikciz_frecency_update",
            "dikciz_gestures_get", "dikciz_gestures_update",
            "dikciz_search_providers_get", "dikciz_search_providers_update",
            "dikciz_profiles_list", "dikciz_profile_switch", "dikciz_profiles_update",
            "dikciz_context_modes_get", "dikciz_context_modes_update",
            "dikciz_context_mode_activate"),
        grant(PERMISSION_DEVICE_READ_V2, "Read device measurements and Do Not Disturb state", "Everything device.read permits, plus reading the Do Not Disturb interruption filter and whether notification-policy access is granted, with dikciz_dnd_get. Setting DND is not included; it needs the explicit command.dndSet grant and owner-granted notification-policy access.",
            "dikciz_device_state", "dikciz_audio_devices", "dikciz_camera_list", "dikciz_camera_capabilities", "dikciz_dnd_get"),
        grant(PERMISSION_EVENTS_READ_V3, "Read the change feed including profile and context-mode changes", "Everything events.read.v2 permits, plus profileChanged and contextModeChanged journal-always metadata (profile/mode ids, actor and reason only; never trigger values or mode composition). events.read and events.read.v2 never receive the T4 types; holding legacy plus v2 plus v3 reads the full journal.",
            "dikciz_event_journal_status", "dikciz_event_journal_read", "dikciz_event_consumer_read",
            "dikciz_event_consumer_ack", "dikciz_event_consumers_list", "dikciz_event_consumer_forget"),
        grant(PERMISSION_APPS_READ_V4, "Read installed apps, intent catalogue, frecency, roles and app shortcuts", "Everything apps.read.v3 permits, plus role holder state with dikciz_roles_list and the launcher shortcut catalogue with dikciz_app_shortcuts (shortcut-host permission required; hidden apps excluded without hidden authority). Shortcut labels are app-supplied text. Launching or pinning shortcuts is not included. apps.read through apps.read.v3 are unchanged.",
            "dikciz_app_catalogue", "dikciz_app_icon", "dikciz_package_info", "dikciz_intent_catalogue",
            "dikciz_frecency_explain", "dikciz_usage_analytics",
            "dikciz_roles_list", "dikciz_app_shortcuts"),
        grant(PERMISSION_APPS_LAUNCH_V2, "Open apps and launch app shortcuts", "Everything apps.launch permits, plus launching one app shortcut with dikciz_shortcut_launch (shortcut-host permission required, hidden authority re-checked). Pinning shortcuts and requesting roles are not included. apps.launch itself is unchanged.",
            "dikciz_app_catalogue", "dikciz_app_icon", "dikciz_package_info", "dikciz_launch_app",
            "dikciz_shortcut_launch"),
        grant(PERMISSION_PRIVILEGED_READ, "Read privileged bridge status and enrolled state", "Read Shizuku bridge status (including server uid/mode) and enrolled-target state (package enabled state, permission grants, app-op modes, role holders, allowlisted setting values) through the allowlisted Shizuku facade. Reads are enrolment-gated per target and the bridge must be owner-enabled on the phone. No privileged write is included; writes need explicit per-operation command.privileged* selector grants, target enrolment, caps and, for destructive operations, per-call phone confirmation.",
            "dikciz_shizuku_status", "dikciz_privileged_state"),
        grant(PERMISSION_FILES_READ_V2, "Read indexed file metadata", "Read file-index status and search the metadata-only file index with dikciz_search_query/dikciz_search_read collection=files (name, path, size, modified time; never contents). Roots are owner-enrolled on the phone. Owner search collections, raw file reads and index rebuild are not included; files.read and search.read are unchanged and do not include the index.", "dikciz_file_index_status", "dikciz_search_query", "dikciz_search_read"),
        grant(PERMISSION_SENSORS_READ_V2, "Read sensors and sensor triggers", "Everything sensors.read permits, plus sensor-trigger definitions, availability and last coarsened state with dikciz_sensor_trigger_status, and authoring visual rules on the sensorTrigger event. Trigger definitions themselves are owner-authored. sensors.read is unchanged.", "dikciz_sensor_readings", "dikciz_sensor_trigger_status"),
        grant(PERMISSION_PLAYBOOKS_READ, "Read playbooks and app state machines", "List, read and validate playbook and per-app state machine definitions and read derived machine status. Definitions are executable configuration: reading them does not run, author or activate anything. Running, advancing, rollback, authoring and run records need explicit command.playbook*/command.appStateMachine* grants plus every inner action grant; activation is owner-only. No existing bundle gains playbook access.",
            "dikciz_playbooks_list", "dikciz_playbook_read", "dikciz_playbook_validate",
            "dikciz_app_state_machines_list", "dikciz_app_state_machine_read",
            "dikciz_app_state_machine_validate", "dikciz_app_state_machine_status"),
        grant(PERMISSION_LIFECYCLE_READ, "Read lifecycle health and sync state", "Read listener/watchdog health, update-check record, backup schedule state, watched package versions and config sync relationship with dikciz_lifecycle_status, dikciz_packages_watch and dikciz_config_sync_status. Target paths, URLs and credentials are never returned to bundle holders. Update check, NAS backup, sync publish/apply, listener heal and token lifecycle need explicit command grants; lifecycle administration is owner-only. No existing bundle gains lifecycle access.",
            "dikciz_lifecycle_status", "dikciz_packages_watch",
            "dikciz_config_sync_status"),
        grant(PERMISSION_LAUNCHER_READ_V5, "Read launcher structure and settings", "Everything launcher.read.v4 permits, plus logging, limits, appearance (widgetDefault/background scopes) and control-ports reads. Appearance scope=themeFile is explicit-grant only and never bundle authority. launcher.read.v4 and earlier are unchanged.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue",
            "dikciz_app_catalogue", "dikciz_config_validate", "dikciz_chrome_get", "dikciz_frecency_get",
            "dikciz_gestures_get", "dikciz_search_providers_get", "dikciz_profiles_list", "dikciz_context_modes_get",
            "dikciz_logging_get", "dikciz_limits_get", "dikciz_appearance_get", "dikciz_control_ports_get"),
        grant(PERMISSION_LAUNCHER_EDIT_V6, "Edit launcher structure and settings", "Everything launcher.edit.v5 permits, plus the launcher.read.v5 settings reads and logging/appearance (widgetDefault/background) writes with hard caps. Limits set, script management, control-ports set, tsnet set and theme-file write are not included. launcher.edit.v5 and earlier are unchanged.",
            "dikciz_home_get", "dikciz_widget_get", "dikciz_launcher_catalogue", "dikciz_provider_catalogue",
            "dikciz_app_catalogue", "dikciz_config_validate", "dikciz_page_manage", "dikciz_widget_manage",
            "dikciz_theme_apply", "dikciz_provider_manage", "dikciz_add_widget", "dikciz_grid_set",
            "dikciz_widget_move", "dikciz_widget_resize", "dikciz_select_page", "dikciz_chrome_get",
            "dikciz_chrome_set", "dikciz_layout_apply", "dikciz_frecency_get", "dikciz_frecency_update",
            "dikciz_gestures_get", "dikciz_gestures_update", "dikciz_search_providers_get", "dikciz_search_providers_update",
            "dikciz_profiles_list", "dikciz_profile_switch", "dikciz_profiles_update", "dikciz_context_modes_get",
            "dikciz_context_modes_update", "dikciz_context_mode_activate", "dikciz_logging_get", "dikciz_limits_get",
            "dikciz_appearance_get", "dikciz_control_ports_get", "dikciz_logging_set", "dikciz_appearance_set"),
        grant(PERMISSION_DIAGNOSTICS_READ, "Read diagnostics", "Redacted launcher log tail, crash logs, tsnet status (never the auth URL), listener status and the diagnostics bundle. Existing logs.read/lifecycle.read holders gain nothing.",
            "dikciz_launcher_logs_tail", "dikciz_crash_logs", "dikciz_tsnet_status",
            "dikciz_listener_status", "dikciz_diagnostics_bundle"),
        grant(PERMISSION_LAUNCHER_SAFE_MODE, "Restart into safe mode", "Restart Frecency into safe mode only (restart with safeMode true). Does not permit a plain restart, leaving safe mode, or any other operation; a plain restart needs the explicit command.restart grant.",
            "dikciz_restart"),
    )
    val GRANTS: List<Grant> by lazy { BASE_GRANTS + DikcizRemoteCapabilities.entries.map { it.grant() } }
    val PERMISSION_IDS: Set<String> by lazy { GRANTS.map { it.id }.toSet() }
    private const val MAXIMUM_PERMISSION_COUNT = 4096
    private val BASE_TOOLS = setOf(
        "dikciz_device_info", "dikciz_control_status", "dikciz_native_data_status", "dikciz_remote_auth_status",
        "dikciz_remote_access_info", "dikciz_search_query", "dikciz_search_read", "dikciz_search_collections",
    )
    private val CONTACT_RESOURCES = setOf("contacts", "phones", "emails", "rawContacts", "contactData")
    private val CALENDAR_RESOURCES = setOf("calendars", "calendarEvents", "calendarInstances", "calendarReminders")
    private val MEDIA_RESOURCES = setOf("images", "audio", "videos")
    private val PROVIDER_WRITE_OPERATIONS = listOf("create", "update", "delete")

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_INFO, "dikciz_remote_access_info",
            "Read the verified caller identity, effective grants, expiresAt, requestsPerMinute and exact smsAddresses restrictions. Restricted SMS reads require filter.address. Local owner bindings need no bearer token. Does not return credentials or verifiers.", emptyMap()),
        DikcizNativeCommands.Definition(TYPE_TOKENS, "dikciz_remote_tokens",
            "Remote access-token administration. Explicit command/action grants can delegate these operations. Creating/updating/rotating credentials can confer full owner authority. catalog lists finite permission grants. list returns metadata; create requires name and permissions and returns its generated token once. update requires id and optional name/permissions/enabled/expiry/rate/SMS-address rules; rotate requires id and returns a replacement token once, invalidating the previous secret immediately; revoke requires id. Optional expiresAt is epoch milliseconds (0 means none), requestsPerMinute is 0..10000 (0 means unlimited), and smsAddresses is an exact address allowlist. Restricted SMS reads require filter.address. Authentication must be enabled before creating tokens. Existing tokens, including disabled tokens, prevent disabling or clearing authentication. Local owner bindings, full-owner credentials and explicit remoteTokens operation grants can administer tokens.",
            mapOf(
                KEY_ACTION to text(16).put("enum", JSONArray(listOf(ACTION_CATALOG, ACTION_LIST, ACTION_CREATE, ACTION_UPDATE, ACTION_REVOKE, ACTION_ROTATE))),
                KEY_ID to text(ID_CHARACTERS).put("pattern", "^[a-f0-9]{16}$"),
                KEY_NAME to text(MAXIMUM_NAME_CHARACTERS).put("minLength", 1),
                KEY_PERMISSIONS to JSONObject().put(KEY_TYPE, "array").put("minItems", 1).put("maxItems", MAXIMUM_PERMISSION_COUNT)
                    .put("uniqueItems", true).put("items", text(256).put("description", "Exact known grant ID from remoteTokens catalog.")),
                KEY_ENABLED to JSONObject().put(KEY_TYPE, "boolean"),
            ) + DikcizTokenRules.FIELDS, setOf(KEY_ACTION), readOnly = false),
    )

    fun catalogue() = JSONArray(catalogueDocument.toString())

    private val catalogueDocument by lazy { JSONArray(GRANTS.map { grant ->
        val access = DikcizRemoteAccess("catalogue", "Grant definition", setOf(grant.id)) { true }
        val tools = if (grant.id.startsWith("command.")) grant.tools else
            DikcizMcpControlPlane.TOOL_COMMANDS.filter { (_, type) -> permits(access, type, null) }.keys
        val expandedBaseline = if (grant.id == SEARCH_READ) setOf("dikciz_search_read", "dikciz_search_query") else emptySet()
        JSONObject().put(KEY_ID, grant.id).put("title", grant.title).put("description", grant.description)
            .put("tools", JSONArray((tools - BASE_TOOLS + expandedBaseline).sorted()))
    }) }

    fun validate(request: JSONObject) {
        val action = request.optString(KEY_ACTION)
        val fields = when (action) {
            ACTION_CATALOG, ACTION_LIST -> setOf(KEY_ACTION)
            ACTION_CREATE -> setOf(KEY_ACTION, KEY_NAME, KEY_PERMISSIONS) + DikcizTokenRules.KEYS
            ACTION_UPDATE -> setOf(KEY_ACTION, KEY_ID, KEY_NAME, KEY_PERMISSIONS, KEY_ENABLED) + DikcizTokenRules.KEYS
            ACTION_REVOKE, ACTION_ROTATE -> setOf(KEY_ACTION, KEY_ID)
            else -> DikcizNativeCommands.invalid("Unknown access-token action")
        }
        if (request.keys().asSequence().any { it !in fields && it !in setOf(KEY_TYPE, KEY_REQUEST_ID) }) DikcizNativeCommands.invalid()
        if (action in setOf(ACTION_CREATE, ACTION_UPDATE) && request.has(KEY_NAME)) validateName(request.getString(KEY_NAME))
        if (action == ACTION_CREATE && (!request.has(KEY_NAME) || !request.has(KEY_PERMISSIONS))) DikcizNativeCommands.invalid("create requires name and permissions")
        if (action in setOf(ACTION_UPDATE, ACTION_REVOKE, ACTION_ROTATE) && !ID_PATTERN.matches(request.optString(KEY_ID))) DikcizNativeCommands.invalid("Invalid token ID")
        if (action == ACTION_UPDATE && fields.minus(setOf(KEY_ACTION, KEY_ID)).none(request::has)) DikcizNativeCommands.invalid("Provide a token update")
        if (request.has(KEY_PERMISSIONS)) permissionSet(request.getJSONArray(KEY_PERMISSIONS))
        DikcizTokenRules.parse(request)
    }
    fun validateName(name: String) {
        if (name.isBlank() || name.length > MAXIMUM_NAME_CHARACTERS || name.any(Char::isISOControl)) DikcizNativeCommands.invalid("Token name must contain 1 to 80 printable characters")
    }
    fun permissionSet(array: JSONArray): Set<String> {
        val values = (0 until array.length()).map { array.opt(it) as? String ?: DikcizNativeCommands.invalid("Invalid permission grant") }
        if (values.isEmpty() || values.size > PERMISSION_IDS.size || values.distinct().size != values.size ||
            values.any { it !in PERMISSION_IDS } || (OWNER in values && values.size != 1)) {
            DikcizNativeCommands.invalid("Choose unique known grants; owner must be selected alone")
        }
        return values.toSet()
    }

    fun resources(access: DikcizRemoteAccess, write: Boolean): Set<String> = buildSet {
        if ((if (write) PERMISSION_CONTACTS_WRITE else PERMISSION_CONTACTS_READ) in access.permissions) {
            addAll(if (write) setOf("rawContacts", "contactData") else CONTACT_RESOURCES)
        }
        if ((if (write) PERMISSION_CALENDAR_WRITE else PERMISSION_CALENDAR_READ) in access.permissions) addAll(CALENDAR_RESOURCES)
        if (!write && PERMISSION_SMS_READ in access.permissions) add("sms")
        if (!write && PERMISSION_CALLS_READ in access.permissions) add("callLog")
        if (!write && PERMISSION_MEDIA_READ in access.permissions) addAll(MEDIA_RESOURCES)
        if (write) retainAll(DikcizContentData.RESOURCES.filterValues { it.writable.isNotEmpty() }.keys)
    }

    fun permits(access: DikcizRemoteAccess, type: String, request: JSONObject?): Boolean {
        val operations = if (type == "contentBatch") request?.optJSONArray("operations") else null
        if (operations != null && operations.length() > 1) {
            return (0 until operations.length()).all { position ->
                val single = JSONObject(request.toString()).put("operations", JSONArray().put(operations.get(position)))
                permitsSingle(access, type, single)
            }
        }
        return permitsSingle(access, type, request)
    }

    private fun permitsSingle(access: DikcizRemoteAccess, type: String, request: JSONObject?): Boolean {
        if (access.isOwner) return true
        // T5: policy authoring is owner-only. Explicit
        // command.policy* grants are inert for scoped tokens (and
        // hidden from their catalogue): a token that could rewrite
        // policy could remove restrictions on itself.
        if (type in DikcizPolicy.TYPES) return false
        // T6: bridge administration, own-shortcut publishing and
        // the received-share inbox are owner-only. Explicit
        // command.bridges*/command.ownShortcutsPublish/
        // command.shareInbox* grants are inert for scoped tokens:
        // a token that could edit bridge allowlists could enrol
        // its own exfiltration destination.
        if (type in DikcizBridges.OWNER_ONLY_TYPES) return false
        // T7: privileged administration is owner-only. Explicit
        // command.privilegedGet/Update grants are inert for scoped
        // tokens: a token that could enrol targets, raise caps or
        // approve confirmations could authorise itself.
        if (type in DikcizPrivileged.OWNER_ONLY_TYPES) return false
        // T8: data-surface administration is owner-only. Explicit
        // command.dataSurface* grants are inert for scoped tokens:
        // a token that could enrol domains, consent widgets or
        // enrol file roots could authorise its own data access.
        if (type in DikcizDataSurface.OWNER_ONLY_TYPES) return false
        // T9: playbook/machine activation is owner-only. Explicit
        // command.playbookActivate/command.appStateMachineActivate
        // grants are inert for scoped tokens: a token that could
        // activate a definition it authored could arm its own
        // workflow.
        if (type in DikcizPlaybooks.OWNER_ONLY_TYPES) return false
        // T10: lifecycle administration is owner-only. Explicit
        // command.lifecycleGet/Update grants are inert for scoped
        // tokens: a token that could set the backup target, update
        // source or heartbeat could authorise its own exfiltration.
        if (type in DikcizLifecycle.OWNER_ONLY_TYPES) return false
        // Settings tranche: sensitive rows (limitsSet, controlPortsSet,
        // tsnetSet, scriptAuthorityManage) are owner-only; explicit
        // grants are inert for scoped tokens.
        if (type in DikcizSettingsPolicy.OWNER_ONLY_SETTINGS_TYPES) return false
        // Appearance scope guard (get and set): themeFile is never
        // bundle authority. Only an explicit command.appearance*
        // grant (all-operations or .scope.themeFile) passes; a null
        // request is catalogue visibility for the bundle scopes.
        if (type in setOf("appearanceGet", "appearanceSet") &&
            request?.optString("scope") == "themeFile"
        ) {
            return DikcizRemoteCapabilities.permits(access, type, request)
        }
        // T8: the files search collection is files.read.v2 only.
        // search.read, files.read and the all-operations explicit
        // command.searchQuery/searchRead grants do not include
        // indexed-file metadata (G1).
        if (type in setOf("searchQuery", "searchRead") &&
            request?.optString("collection") == "files"
        ) {
            return PERMISSION_FILES_READ_V2 in access.permissions
        }
        val tool = DikcizMcpControlPlane.toolNameForCommand(type) ?: return false
        if (tool == "dikciz_restart") {
            // Safe-mode entry is its own explicit grant, separate from a
            // plain restart and never part of launcher.edit. A null request
            // is catalogue visibility: either grant may see the tool.
            val explicitRestart = DikcizRemoteCapabilities.permits(access, type, request)
            return when {
                request == null -> explicitRestart || PERMISSION_LAUNCHER_SAFE_MODE in access.permissions
                request.optBoolean("safeMode") -> PERMISSION_LAUNCHER_SAFE_MODE in access.permissions
                else -> explicitRestart
            }
        }
        // T3 schema widenings (G1): appCatalogue sort=frecency and
        // includeHidden=true, and explain/analytics includeHidden=true,
        // are new capability variants. Existing bundle holders
        // (apps.read/v2, launcher.read/v2/edit/v3) and sort-specific
        // explicit holders gain neither; only the new bundles, the
        // all-operations explicit grant, or frecency authority pass.
        if (tool == "dikciz_app_catalogue" && request != null) {
            val sort = request.optString("sort", "label")
            val includeHidden = request.optBoolean("includeHidden")
            if (sort == "frecency" || includeHidden) {
                val explicit = DikcizRemoteCapabilities.permits(access, type, request)
                val catalogueAccess = explicit ||
                    BASE_GRANTS.any { it.id in access.permissions && tool in it.tools }
                if (!catalogueAccess) return false
                if (sort == "frecency" && !explicit &&
                    PERMISSION_APPS_READ_V3 !in access.permissions &&
                    PERMISSION_APPS_READ_V4 !in access.permissions
                ) return false
                if (includeHidden && !maySeeHiddenRemote(access)) return false
                return true
            }
        }
        // T4 rule vocabulary (G1): an existing explicit
        // automationRuleSave/Preview holder does not silently gain
        // T4 events/commands. A rule using them additionally needs
        // launcher.edit.v5, or explicit grants for each T4 command
        // used (and events.read.v3 for profile/mode events).
        if (type in setOf(
                DikcizAutomationRules.TYPE_SAVE,
                DikcizAutomationRules.TYPE_PREVIEW,
            ) && request != null
        ) {
            val rule = request.optJSONObject("rule")
            if (rule != null) {
                val event = rule.optString("event")
                val commands = rule.optJSONArray("commands")
                val t4Commands = (0 until (commands?.length() ?: 0))
                    .mapNotNull { commands?.optJSONObject(it)?.optString("type") }
                    .filter { it in DikcizAutomationRules.T4_COMMANDS }
                val usesT4 = event in DikcizAutomationRules.T4_EVENTS ||
                    t4Commands.isNotEmpty()
                if (usesT4 && PERMISSION_LAUNCHER_EDIT_V5 !in access.permissions) {
                    val commandsOk = t4Commands.all { commandType ->
                        DikcizRemoteCapabilities.permits(
                            access, commandType, JSONObject(),
                        )
                    }
                    val eventOk = event !in setOf(
                        "profileChanged", "contextModeChanged",
                    ) || PERMISSION_EVENTS_READ_V3 in access.permissions
                    // Non-T4-feed T4 events still need the new bundle:
                    // they were not in the rule vocabulary before.
                    val otherEventOk = event !in DikcizAutomationRules.T4_EVENTS ||
                        event in setOf("profileChanged", "contextModeChanged")
                    if (!commandsOk || !eventOk || !otherEventOk) return false
                }
            }
        }
        // T7 rule vocabulary (G1): an existing explicit
        // automationRuleSave/Preview holder does not silently gain
        // notification triage. A rule on notificationPosted/
        // notificationRemoved or using the notificationManage
        // command additionally needs explicit command grants for
        // each notificationManage action used (dismiss/snooze);
        // the event alone needs notifications.read. The private
        // per-app notification policy and second gate still apply
        // at execution.
        if (type in setOf(
                DikcizAutomationRules.TYPE_SAVE,
                DikcizAutomationRules.TYPE_PREVIEW,
            ) && request != null
        ) {
            val rule = request.optJSONObject("rule")
            if (rule != null) {
                val event = rule.optString("event")
                val commands = rule.optJSONArray("commands")
                val triageActions = (0 until (commands?.length() ?: 0))
                    .mapNotNull { commands?.optJSONObject(it) }
                    .filter { it.optString("type") == "notificationManage" }
                    .map { it.optString("action") }
                val usesTriage = event in setOf(
                    "notificationPosted", "notificationRemoved",
                ) || triageActions.isNotEmpty()
                if (usesTriage) {
                    val eventOk = event !in setOf(
                        "notificationPosted", "notificationRemoved",
                    ) || PERMISSION_NOTIFICATIONS_READ in
                        access.permissions ||
                        PERMISSION_NOTIFICATIONS_CONTROL in
                        access.permissions
                    val commandsOk = triageActions.all { action ->
                        DikcizRemoteCapabilities.permits(
                            access, "notificationManage",
                            JSONObject().put(KEY_ACTION, action),
                        )
                    }
                    if (!eventOk || !commandsOk) return false
                }
            }
        }
        // T8 rule vocabulary (G1): an existing explicit
        // automationRuleSave/Preview holder does not silently gain
        // sensor-trigger rules; they additionally need
        // sensors.read.v2.
        if (type in setOf(
                DikcizAutomationRules.TYPE_SAVE,
                DikcizAutomationRules.TYPE_PREVIEW,
            ) && request != null &&
            request.optJSONObject("rule")?.optString("event") ==
            "sensorTrigger" &&
            PERMISSION_SENSORS_READ_V2 !in access.permissions
        ) {
            return false
        }
        if (tool in setOf("dikciz_frecency_explain", "dikciz_usage_analytics") &&
            request?.optBoolean("includeHidden") == true &&
            !maySeeHiddenRemote(access)
        ) return false
        if (DikcizRemoteCapabilities.permits(access, type, request)) return true
        val general = tool in BASE_TOOLS || BASE_GRANTS.any { it.id in access.permissions && tool in it.tools }
        return when (tool) {
            "dikciz_content_query" -> resources(access, false).let { it.isNotEmpty() && (request == null || request.optString("resource") in it) }
            "dikciz_content_write" -> resources(access, true).let { it.isNotEmpty() && (request == null || request.optString("resource") in it) }
            "dikciz_content_batch" -> resources(access, true).let { allowed ->
                allowed.isNotEmpty() && (request == null || request.optJSONArray("operations")?.let { operations ->
                    (0 until operations.length()).all { operations.optJSONObject(it)?.optString("resource") in allowed }
                } == true)
            }
            "dikciz_call_control" -> callActions(access).let { it.isNotEmpty() && (request == null || request.optString(KEY_ACTION) in it) }
            "dikciz_accessibility_action" -> general && (request == null ||
                DikcizAccessibilityNodeAction.fromPersistedValue(request.optString(KEY_ACTION))?.usesClipboard != true)
            "dikciz_app_action" -> (PERMISSION_APPS_LAUNCH in access.permissions ||
                PERMISSION_APPS_LAUNCH_V2 in access.permissions) &&
                (request == null || request.optString(KEY_ACTION) in APP_ACTIONS)
            "dikciz_file_manage" -> PERMISSION_FILES_READ in access.permissions && (request == null || request.optString(KEY_ACTION) in FILE_ACTIONS)
            "dikciz_search_query", "dikciz_search_read" -> request == null || request.optString("collection", DOCS_COLLECTION) in setOf(DOCS_COLLECTION, TOOLS_COLLECTION) || SEARCH_READ in access.permissions
            else -> general
        }
    }

    /**
     * Which grant authorised this call, for audit `authorizedBy`
     * (design §3.3): deterministic precedence explicit `command.*`
     * selector grant, then bundle grant, then BASE_TOOLS, then owner.
     * Returns null exactly when [permits] is false.
     */
    fun authorize(access: DikcizRemoteAccess, type: String, request: JSONObject?): String? {
        if (!permits(access, type, request)) return null
        if (access.isOwner) return OWNER
        val explicit = DikcizRemoteCapabilities.authorizingGrants(access, type, request)
        if (explicit.isNotEmpty()) return explicit.joinToString("+")
        val tool = DikcizMcpControlPlane.toolNameForCommand(type)
        // Bundle special cases permitsSingle cannot see from tool lists.
        val special = when (tool) {
            "dikciz_restart" ->
                if (request?.optBoolean("safeMode") == true &&
                    PERMISSION_LAUNCHER_SAFE_MODE in access.permissions
                ) PERMISSION_LAUNCHER_SAFE_MODE else null
            "dikciz_content_query" -> resourceBundle(access, request?.optString("resource"), false)
            "dikciz_content_write" -> resourceBundle(access, request?.optString("resource"), true)
            "dikciz_content_batch" -> {
                val operations = request?.optJSONArray("operations")
                val bundles = sortedSetOf<String>()
                var complete = operations != null && operations.length() > 0
                if (operations != null) {
                    for (index in 0 until operations.length()) {
                        val bundle = resourceBundle(
                            access, operations.optJSONObject(index)?.optString("resource"), true,
                        )
                        if (bundle == null) complete = false else bundles += bundle
                    }
                }
                if (complete) bundles.joinToString("+") else null
            }
            "dikciz_call_control" -> when {
                PERMISSION_CALLS_CONTROL in access.permissions -> PERMISSION_CALLS_CONTROL
                PERMISSION_CALLS_READ in access.permissions -> PERMISSION_CALLS_READ
                else -> null
            }
            "dikciz_app_catalogue" -> when {
                (request?.optString("sort") == "frecency" ||
                    request?.optBoolean("includeHidden") == true) &&
                    PERMISSION_APPS_READ_V4 in access.permissions ->
                    PERMISSION_APPS_READ_V4
                (request?.optString("sort") == "frecency" ||
                    request?.optBoolean("includeHidden") == true) &&
                    PERMISSION_APPS_READ_V3 in access.permissions ->
                    PERMISSION_APPS_READ_V3
                request?.optBoolean("includeHidden") == true &&
                    PERMISSION_LAUNCHER_READ_V3 in access.permissions ->
                    PERMISSION_LAUNCHER_READ_V3
                request?.optBoolean("includeHidden") == true &&
                    PERMISSION_LAUNCHER_EDIT_V4 in access.permissions ->
                    PERMISSION_LAUNCHER_EDIT_V4
                else -> null
            }
            "dikciz_app_action" -> when {
                PERMISSION_APPS_LAUNCH_V2 in access.permissions ->
                    PERMISSION_APPS_LAUNCH_V2
                PERMISSION_APPS_LAUNCH in access.permissions ->
                    PERMISSION_APPS_LAUNCH
                else -> null
            }
            "dikciz_file_manage" ->
                if (PERMISSION_FILES_READ in access.permissions) PERMISSION_FILES_READ else null
            "dikciz_search_query", "dikciz_search_read" ->
                when {
                    request?.optString("collection") == "files" &&
                        PERMISSION_FILES_READ_V2 in access.permissions ->
                        PERMISSION_FILES_READ_V2
                    request != null &&
                        request.optString("collection", DOCS_COLLECTION) !in
                        setOf(DOCS_COLLECTION, TOOLS_COLLECTION) &&
                        SEARCH_READ in access.permissions -> SEARCH_READ
                    else -> null
                }
            else -> null
        }
        if (special != null) return special
        val bundle = BASE_GRANTS.filter { it.id in access.permissions && tool in it.tools }
            .minByOrNull { it.id }
        if (bundle != null) return bundle.id
        if (tool in BASE_TOOLS) return "base"
        // permits() said yes but no named grant matched: report that
        // honestly rather than a null authorizedBy on a success.
        return "permitted"
    }

    /**
     * Remote hidden-app authority delegates to the one predicate,
     * [DikcizActorPipeline.maySeeHidden]; see its documentation for
     * the bundle list and the command.appCatalogue / configGet
     * decisions. This wrapper exists only so remote call sites name
     * their access object, never to re-derive the rule.
     */
    fun maySeeHiddenRemote(access: DikcizRemoteAccess): Boolean =
        DikcizActorPipeline.maySeeHidden(DikcizActor.token(access))

    private fun resourceBundle(
        access: DikcizRemoteAccess,
        resource: String?,
        write: Boolean,
    ): String? {
        val candidates = listOf(
            (if (write) PERMISSION_CONTACTS_WRITE else PERMISSION_CONTACTS_READ) to
                if (write) setOf("rawContacts", "contactData") else CONTACT_RESOURCES,
            (if (write) PERMISSION_CALENDAR_WRITE else PERMISSION_CALENDAR_READ) to
                CALENDAR_RESOURCES,
            PERMISSION_SMS_READ to setOf("sms"),
            PERMISSION_CALLS_READ to setOf("callLog"),
            PERMISSION_MEDIA_READ to MEDIA_RESOURCES,
        )
        return candidates.firstOrNull { (id, resources) ->
            id in access.permissions && (resource == null || resource in resources) &&
                (!write || id.endsWith(".write"))
        }?.first
    }

    fun filterCatalogue(document: JSONObject, access: DikcizRemoteAccess?): JSONObject {
        if (access == null || access.isOwner) return document
        access.requireCurrent()
        val tools = document.getJSONArray("tools")
        val visible = JSONArray()
        for (position in 0 until tools.length()) {
            val tool = JSONObject(tools.getJSONObject(position).toString())
            val type = DikcizMcpControlPlane.TOOL_COMMANDS[tool.getString(KEY_NAME)] ?: continue
            if (!permits(access, type, null)) continue
            val properties = tool.getJSONObject("inputSchema").getJSONObject("properties")
            val explicit = DikcizRemoteCapabilities.permits(access, type, null)
            if (explicit) DikcizRemoteCapabilities.filterSchema(type, tool.getJSONObject("inputSchema"), access)
            if (!explicit) when (tool.getString(KEY_NAME)) {
                "dikciz_content_query" -> properties.getJSONObject("resource").put("enum", JSONArray(resources(access, false).sorted()))
                "dikciz_content_write" -> properties.getJSONObject("resource").put("enum", JSONArray(resources(access, true).sorted()))
                "dikciz_content_batch" -> properties.getJSONObject("operations").getJSONObject("items")
                    .getJSONObject("properties").getJSONObject("resource").put("enum", JSONArray(resources(access, true).sorted()))
                "dikciz_call_control" -> properties.getJSONObject(KEY_ACTION).put("enum", JSONArray(callActions(access).sorted()))
                "dikciz_accessibility_action" -> properties.getJSONObject(KEY_ACTION).put("enum", JSONArray(
                    DikcizAccessibilityNodeAction.entries.filterNot { it.usesClipboard }.map { it.persistedValue },
                ))
                "dikciz_app_action" -> properties.getJSONObject(KEY_ACTION).put("enum", JSONArray(APP_ACTIONS.sorted()))
                "dikciz_file_manage" -> properties.getJSONObject(KEY_ACTION).put("enum", JSONArray(FILE_ACTIONS.sorted()))
            }
            if (tool.getString(KEY_NAME) == "dikciz_app_catalogue") {
                // Scoped schema must not advertise variants the token
                // cannot use: frecency sort and includeHidden are T3
                // widenings existing holders do not gain (G1).
                val sortSchema = properties.optJSONObject("sort")
                val sortEnum = sortSchema?.optJSONArray("enum")
                if (sortSchema != null && sortEnum != null &&
                    PERMISSION_APPS_READ_V3 !in access.permissions &&
                    PERMISSION_APPS_READ_V4 !in access.permissions &&
                    !DikcizRemoteCapabilities.permits(
                        access, type,
                        JSONObject().put("sort", "frecency"),
                    )
                ) {
                    sortSchema.put("enum", JSONArray(
                        (0 until sortEnum.length()).map(sortEnum::optString)
                            .filter { it != "frecency" },
                    ))
                }
                if (!maySeeHiddenRemote(access)) properties.remove("includeHidden")
            }
            val name = tool.getString(KEY_NAME)
            if (!explicit && (name == "dikciz_file_manage" || (name == "dikciz_call_control" && callActions(access) == setOf("state")))) {
                tool.getJSONObject("annotations").put("readOnlyHint", true).put("destructiveHint", false)
                tool.put("description", if (name == "dikciz_file_manage") {
                    "Read file metadata or search accessible files. Only stat and search are permitted by this token. Protected credential paths remain inaccessible."
                } else "Read current native call state. This token permits action state only. Android permissions still apply.")
            }
            if (name == "dikciz_restart" && PERMISSION_LAUNCHER_SAFE_MODE in access.permissions &&
                !DikcizRemoteCapabilities.permits(access, type, JSONObject())
            ) {
                tool.put("description", "Restart Frecency into safe mode. This token permits safeMode true only; a plain restart is denied. Reconnect and verify safeMode through dikciz_control_status.")
            }
            if (name == "dikciz_sim_list" && !mayReadSimNumbers(access)) {
                tool.put("description", "Read active SIM subscription selection metadata with pagination. This token cannot read own phone numbers or request their permission. READ_PHONE_STATE is required.")
            }
            visible.put(tool)
        }
        access.requireCurrent()
        return JSONObject(document.toString()).put("tools", visible)
    }

    fun filterResult(type: String, result: JSONObject, access: DikcizRemoteAccess?): JSONObject {
        if (access == null || access.isOwner) return result
        access.requireCurrent()
        when (type) {
            "nativeDataStatus" -> {
                val rows = result.getJSONArray("resources")
                val resources = (0 until rows.length()).map { rows.getJSONObject(it).getString("resource") }
                val readable = resources.filter { permits(access, "contentQuery", JSONObject().put("resource", it)) }.toSet()
                val writable = resources.filter { resource ->
                    PROVIDER_WRITE_OPERATIONS.any { operation ->
                        val write = JSONObject().put("resource", resource).put("operation", operation)
                        permits(access, "contentWrite", write) ||
                            permits(access, "contentBatch", JSONObject().put("operations", JSONArray().put(write)))
                    }
                }.toSet()
                result.put("resources", JSONArray((0 until rows.length()).map(rows::getJSONObject).filter {
                    it.getString("resource") in readable || it.getString("resource") in writable
                }.map {
                    if (it.getString("resource") !in writable) {
                        it.put("writableColumns", JSONArray()).put("requiredCreateFields", JSONArray()).put("writeGranted", false).put("writeEnrolled", false)
                    }
                    if (it.getString("resource") !in readable) it.put("readGranted", false).put("readEnrolled", false)
                    it
                }))
            }
            "controlStatus" -> {
                val commands = result.getJSONArray("commands")
                result.put("commands", JSONArray((0 until commands.length()).map(commands::getJSONObject).filter {
                    permits(access, it.getString(KEY_TYPE), null)
                }))
                result.put("events", if (PERMISSION_EVENTS_READ in access.permissions) result.getJSONArray("events") else JSONArray())
                val safe = result.optJSONArray("safeModeAllowedCommands")
                if (safe != null) result.put("safeModeAllowedCommands", JSONArray((0 until safe.length()).map(safe::getString).filter {
                    permits(access, it, null)
                }))
            }
            "appCatalogue" -> {
                // Handler already withholds these; strip again so a
                // future handler change cannot leak frecency scores or
                // hidden flags to a scoped caller without T3 authority.
                val mayFrecency = PERMISSION_APPS_READ_V3 in access.permissions ||
                    PERMISSION_APPS_READ_V4 in access.permissions ||
                    DikcizRemoteCapabilities.permits(
                        access, type, JSONObject().put("sort", "frecency"),
                    )
                val rows = result.optJSONArray("apps")
                if (rows != null) {
                    for (position in 0 until rows.length()) {
                        val row = rows.getJSONObject(position)
                        if (!mayFrecency) row.remove("frecencyScore")
                        if (!maySeeHiddenRemote(access)) row.remove("hidden")
                    }
                }
                if (!maySeeHiddenRemote(access)) result.remove("hiddenCount")
            }
            "frecencyExplain", "usageAnalytics" -> {
                if (!maySeeHiddenRemote(access)) {
                    val rows = result.optJSONArray("apps")
                    if (rows != null) {
                        result.put("apps", JSONArray(
                            (0 until rows.length()).map(rows::getJSONObject)
                                .filter { !it.optBoolean("hidden") &&
                                    it.optJSONObject("components")
                                        ?.optBoolean("hidden") != true },
                        ))
                    }
                }
            }
            "searchProvidersGet" -> {
                // Bundle holders see registry shape and custom action
                // titles only. File roots and the web template are
                // private state, visible to owner and explicit
                // command.searchProvidersGet holders only.
                if (!DikcizRemoteCapabilities.permits(access, type, null)) {
                    val roots = result.optJSONArray("fileRoots")
                    if (roots != null) {
                        result.put("fileRootCount", roots.length())
                    }
                    result.remove("fileRoots")
                    result.remove("webSearchUrlTemplate")
                    result.put("privateStateRedacted", true)
                }
            }
            "contextModesGet" -> {
                // Bundle holders see trigger kinds, not SSID or
                // location values (home/work identifiers).
                if (!DikcizRemoteCapabilities.permits(access, type, null)) {
                    val modes = result.optJSONArray("modes")
                    if (modes != null) {
                        for (position in 0 until modes.length()) {
                            val triggers = modes.getJSONObject(position)
                                .optJSONArray("triggers") ?: continue
                            for (index in 0 until triggers.length()) {
                                val trigger = triggers.getJSONObject(index)
                                trigger.remove("ssid")
                                trigger.remove("latitude")
                                trigger.remove("longitude")
                            }
                        }
                    }
                    result.put("triggerValuesRedacted", true)
                }
            }
            "simList" -> if (!mayReadSimNumbers(access)) {
                val rows = result.getJSONArray("items")
                for (position in 0 until rows.length()) rows.getJSONObject(position)
                    .put("phoneNumber", JSONObject.NULL).put("phoneNumberStatus", "access_denied")
                result.put("phoneNumberPermissionGranted", false).put("phoneNumbersAllowed", false)
                result.remove(DikcizPermissionRequests.KEY_RECOVERY)
            }
        }
        return result
    }
    fun mayReadSimNumbers(access: DikcizRemoteAccess): Boolean = access.isOwner ||
        PERMISSION_SIM_READ in access.permissions || DikcizRemoteCapabilities.permits(access, "simList", null)

    /**
     * Result/schema filter facets for one registry cell (B3): everything
     * filterResult/filterCatalogue lets this access see or learn beyond
     * the bare permits() verdict for the cell. Attenuation requires the
     * child's facets to be a subset of the parent's, so e.g. a parent
     * holding sms.send (simList permitted, numbers stripped) cannot
     * delegate command.simList (numbers visible). Standard-class cells
     * have no facets; adding a filter means changing the cell's class,
     * which the security snapshot treats as widening.
     */
    fun capabilityFacets(access: DikcizRemoteAccess, cell: DikcizCommandCell): Set<String> {
        if (access.isOwner) return setOf("owner")
        val facets = mutableSetOf<String>()
        when (cell.resultFilterClass) {
            "simNumbers" -> if (mayReadSimNumbers(access)) facets += "result:simNumbers"
            "t4PrivateState" -> if (
                DikcizRemoteCapabilities.permits(access, cell.type, null)
            ) facets += "result:t4PrivateState"
            "t4TriggerValues" -> if (
                DikcizRemoteCapabilities.permits(access, cell.type, null)
            ) facets += "result:t4TriggerValues"
            "nativeResources" -> {
                for (resource in DikcizContentData.RESOURCES.keys) {
                    if (permits(access, "contentQuery", JSONObject().put("resource", resource))) {
                        facets += "result:resourceRead:$resource"
                    }
                    val writable = PROVIDER_WRITE_OPERATIONS.any { operation ->
                        val write = JSONObject().put("resource", resource).put("operation", operation)
                        permits(access, "contentWrite", write) ||
                            permits(access, "contentBatch", JSONObject().put(
                                "operations", JSONArray().put(write),
                            ))
                    }
                    if (writable) facets += "result:resourceWrite:$resource"
                }
            }
            "controlCommands" -> {
                for (type in DikcizCommandRegistry.CELLS.map { it.type }.distinct()) {
                    if (type in DikcizCommandRegistry.LOCAL_TYPES) continue
                    if (permits(access, type, null)) facets += "result:command:$type"
                }
                if (PERMISSION_EVENTS_READ in access.permissions) facets += "result:events"
            }
            "standard" -> Unit
            else -> facets += "result:unknown:${cell.resultFilterClass}"
        }
        when (cell.schemaFilterClass) {
            "standard" -> Unit
            // Selector-value visibility: every registry value for this
            // type's selector fields that permits() accepts is a schema
            // enum value filterCatalogue/filterSchema may expose.
            else -> {
                for (sibling in DikcizCommandRegistry.CELLS.filter { it.type == cell.type }) {
                    val probe = JSONObject()
                    for ((field, value) in sibling.predicate) {
                        when (value) {
                            DikcizCommandRegistry.ABSENT -> Unit
                            DikcizCommandRegistry.OWNER_COLLECTION ->
                                probe.put(field, "owner-collection-probe")
                            DikcizCommandRegistry.RESERVED_COLLECTION -> probe.put(field, "docs")
                            "true" -> probe.put(field, true)
                            "false" -> probe.put(field, false)
                            else -> probe.put(field, value)
                        }
                    }
                    if (cell.type == "contentBatch") {
                        val operation = JSONObject()
                            .put("resource", sibling.predicate["resource"] ?: "contacts")
                            .put("operation", sibling.predicate["operation"] ?: "create")
                        probe.put("operations", JSONArray().put(operation))
                    }
                    if (permits(access, cell.type, probe)) {
                        facets += "schema:${cell.schemaFilterClass}:${sibling.id}"
                    }
                }
                // Catalogue description/annotation facets filterCatalogue
                // derives from the grant shape, not the selector values.
                if (cell.type == "fileManage" && PERMISSION_FILES_READ in access.permissions &&
                    !DikcizRemoteCapabilities.permits(access, cell.type, null)
                ) facets += "schema:fileReadOnlyAnnotation"
                if (cell.type == "callControl" && callActions(access) == setOf("state") &&
                    !DikcizRemoteCapabilities.permits(access, cell.type, null)
                ) facets += "schema:callStateOnlyAnnotation"
                if (cell.type == "restart" &&
                    PERMISSION_LAUNCHER_SAFE_MODE in access.permissions &&
                    !DikcizRemoteCapabilities.permits(access, cell.type, JSONObject())
                ) facets += "schema:restartSafeModeOnly"
            }
        }
        return facets
    }

    private fun callActions(access: DikcizRemoteAccess): Set<String> = when {
        PERMISSION_CALLS_CONTROL in access.permissions -> setOf("state", "place", "answer", "end")
        PERMISSION_CALLS_READ in access.permissions -> setOf("state")
        else -> emptySet()
    }
    private fun text(maximum: Int) = JSONObject().put(KEY_TYPE, "string").put("maxLength", maximum)
    private val APP_ACTIONS = setOf("launch", "appInfo")
    private val FILE_ACTIONS = setOf("stat", "search")
}
