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
            // C4: a direct category write refused for a
            // propose-only bundle names the missing grant.
            val action = request?.optString(
                DikcizAutomationControlPlane.KEY_ACTION,
            ).orEmpty()
            val detail = if (
                type == "categoryManage" && action.isNotBlank() &&
                action != "propose" && !isOwner
            ) {
                "Direct category changes need the owner or " +
                    "explicit command.categoryManage.action.$action; " +
                    "launcher.edit.v7 may only propose " +
                    "(action=propose) for owner review."
            } else {
                "This token does not grant access to this " +
                    "operation. Read remoteAccessInfo for grants."
            }
            throw DikcizAutomationRequestException(
                DikcizRemotePolicy.ERROR_DENIED, detail,
            )
        }
    }
    fun toJson() = rules.write(JSONObject().put(DikcizRemotePolicy.KEY_ID, id).put(DikcizRemotePolicy.KEY_NAME, name).put("owner", isOwner)
        .put(DikcizRemotePolicy.KEY_PERMISSIONS, JSONArray(permissions.sorted())))
}

internal object DikcizRemotePolicy {
    const val OWNER = "owner"
    const val PERMISSION_CONTACTS_READ = "contacts.read"
    const val PERMISSION_CONTACTS_WRITE = "contacts.write"
    const val PERMISSION_CALENDAR_READ = "calendar.read"
    const val PERMISSION_CALENDAR_WRITE = "calendar.write"
    const val PERMISSION_SCREEN_CAPTURE = "screen.capture"
    const val PERMISSION_UI_READ = "ui.read"
    const val PERMISSION_APPS_READ = "apps.read"
    const val PERMISSION_APPS_LAUNCH = "apps.launch"
    const val PERMISSION_DEVICE_READ = "device.read"
    const val PERMISSION_NOTIFICATIONS_READ = "notifications.read"
    const val PERMISSION_NOTIFICATIONS_CONTROL = "notifications.control"
    const val PERMISSION_FILES_READ = "files.read"
    const val PERMISSION_LOGS_READ = "logs.read"
    const val PERMISSION_EVENTS_READ = "events.read"
    const val PERMISSION_SEARCH_WRITE = "search.write"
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
    // T7: accessibility gesture/global actions, the
    // important-notifications projection and media control are
    // explicit per-operation selector grants only: there is
    // deliberately no privileged bundle, and ui.control /
    // notifications.* / media.read are unchanged and do not
    // include them.
    // T8 bundles are new IDs (G1): existing holders gain nothing.
    // files.read.v2 is the indexed-file metadata surface (status +
    // search collection=files only); files.read and search.read do
    // not include it, and it does not include owner collections.
    // sensors.read.v2 adds sensor-trigger status to sensors.read.
    // Data projections and file-index rebuild are explicit-grant
    // only; data-surface administration is owner-only.
    const val PERMISSION_FILES_READ_V2 = "files.read.v2"
    // T10 bundle is a new ID (G1): existing holders gain nothing.
    // lifecycle.read covers health/status/watch/sync-status reads
    // only. Update check (egress), NAS backup, sync publish/apply,
    // listener heal and token lifecycle are explicit-grant only;
    // lifecycle administration is owner-only.
    const val PERMISSION_LIFECYCLE_READ = "lifecycle.read"
    // Settings/diagnostics bundles are new IDs (G1): existing
    // holders gain nothing. Sensitive settings rows (limitsSet,
    // controlPortsSet, tsnetSet) are in no bundle.
    const val PERMISSION_LAUNCHER_READ_V5 = "launcher.read.v5"
    const val PERMISSION_LAUNCHER_EDIT_V6 = "launcher.edit.v6"
    // Categories bundles are new IDs (G1): existing holders
    // gain nothing. Category membership names the owner's app
    // organisation, so list/suggest never ride older reads.
    const val PERMISSION_LAUNCHER_READ_V6 = "launcher.read.v6"
    const val PERMISSION_LAUNCHER_EDIT_V7 = "launcher.edit.v7"
    const val PERMISSION_DIAGNOSTICS_READ = "diagnostics.read"
    const val ACTION_CATALOG = "catalog"
    const val ACTION_LIST = "list"
    const val ACTION_CREATE = "create"
    const val ACTION_UPDATE = "update"
    const val ACTION_REVOKE = "revoke"
    const val ACTION_ROTATE = "rotate"
    const val ACTION_SELF_DISABLE = "selfDisable"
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
        grant(OWNER, "Full owner access", "All operations, including shell, configuration and access-token administration."),
        grant(PERMISSION_CONTACTS_READ, "Read contacts", "Read contacts, phone numbers, email addresses and contact data."),
        grant(PERMISSION_CONTACTS_WRITE, "Edit contacts", "Create, change or delete contact records. Does not grant contact reads."),
        grant(PERMISSION_CALENDAR_READ, "Read calendars", "Read calendars, agenda entries and reminders."),
        grant(PERMISSION_CALENDAR_WRITE, "Edit calendars", "Create, change or delete calendar records."),
        grant(PERMISSION_SCREEN_CAPTURE, "Capture screenshots", "Read screenshots of the launcher and other visible apps.", "frecency_screenshot", "frecency_display_screenshot"),
        grant(PERMISSION_UI_READ, "Read UI components", "Read visible launcher and Accessibility structures, text and semantic IDs.", "frecency_snapshot", "frecency_ui_dump", "frecency_accessibility_snapshot", "frecency_find", "frecency_wait_for"),
        grant(UI_CONTROL, "Read and control other apps", "Broad UI authority, including actions such as messaging inside other apps. Does not permit changing Frecency itself.", "frecency_snapshot", "frecency_ui_dump", "frecency_accessibility_snapshot", "frecency_find", "frecency_wait_for", "frecency_accessibility_action"),
        grant(PERMISSION_APPS_READ, "Read installed apps", "Read launchable apps, icons and package metadata.", "frecency_app_catalogue", "frecency_app_icon", "frecency_package_info"),
        grant(PERMISSION_APPS_LAUNCH, "Open apps", "Read app metadata, open apps and show their Android app-info screen.", "frecency_app_catalogue", "frecency_app_icon", "frecency_package_info", "frecency_launch_app"),
        grant(PERMISSION_DEVICE_READ, "Read device measurements", "Read battery, memory/storage and device state.", "frecency_device_state"),
        grant(PERMISSION_NOTIFICATIONS_READ, "Read notifications", "Read notification contents and action metadata.", "frecency_notifications_list"),
        grant(PERMISSION_NOTIFICATIONS_CONTROL, "Act on notifications", "Read notifications, dismiss, snooze and send inline replies, which can send messages.", "frecency_notifications_list", "frecency_notification_manage"),
        grant(PERMISSION_FILES_READ, "Read files", "Read and search all files Frecency can access, excluding protected credentials.", "frecency_file_list", "frecency_file_read"),
        grant(PERMISSION_LOGS_READ, "Read logs (legacy)", "Legacy grant for the removed script-log snapshot (0.97.0); inert. Use diagnostics.read for the redacted launcher log tail."),
        grant(PERMISSION_EVENTS_READ, "Read legacy automation events", "Read dispatched event history and live launcher broadcasts from the legacy grant epoch, including payloads from every permitted Android source. Does not include T2 change-feed types (configChanged, appLaunched, agentCardPosted, agentCardAction) live or in the journal; those need events.read.v2. Holding both epochs reads the full journal.", "frecency_event_journal_status", "frecency_event_journal_read"),
        grant(SEARCH_READ, "Read owner search collections", "Read explicitly indexed owner text in every custom search collection."),
        grant(PERMISSION_SEARCH_WRITE, "Edit owner search collections", "Upsert, remove or clear custom indexes. Built-in documentation and tools remain protected.", "frecency_search_index"),
        grant(PERMISSION_LAUNCHER_READ, "Read launcher structure", "Read the page map, individual widgets, the launcher catalogue (widget packages, themes, fonts, wallpapers), the Android provider-widget catalogue and the app catalogue, and dry-run validate a configuration document. Does not read the full configuration document, screenshots or the semantic UI tree.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate"),
        grant(PERMISSION_LAUNCHER_EDIT, "Edit launcher structure", "Everything launcher.read permits, plus page management (create, delete, rename, move, lock, set home), widget management (delete, patch, save HTML widgets to the library), adding/moving/resizing widgets, grid changes, page selection, theme application and provider-widget add/reconfigure. Provider add may ask the phone owner to approve binding or configuration. Does not permit configuration replace/seed/reset, tap or other UI injection, shell, app uninstall or other app actions, restart or safe-mode entry; those need their own explicit grants.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate",
            "frecency_page_manage", "frecency_widget_manage", "frecency_theme_apply", "frecency_provider_manage",
            "frecency_add_widget", "frecency_grid_set", "frecency_widget_move", "frecency_widget_resize", "frecency_select_page"),
        grant(PERMISSION_LAUNCHER_READ_V2, "Read launcher structure and chrome", "Everything launcher.read permits, plus reading the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with frecency_chrome_get. The chrome read returns configuration only, never the dock app list or usage data. launcher.read itself is unchanged and does not include the chrome read.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate", "frecency_chrome_get"),
        grant(PERMISSION_LAUNCHER_EDIT_V2, "Edit launcher structure and chrome", "Everything launcher.edit permits, plus reading and setting the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with frecency_chrome_get and frecency_chrome_set. launcher.edit itself is unchanged and does not include chrome access; those need this bundle or the explicit command.chromeGet and command.chromeSet grants.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate",
            "frecency_page_manage", "frecency_widget_manage", "frecency_theme_apply", "frecency_provider_manage",
            "frecency_add_widget", "frecency_grid_set", "frecency_widget_move", "frecency_widget_resize", "frecency_select_page",
            "frecency_chrome_get", "frecency_chrome_set"),
        grant(PERMISSION_LAUNCHER_EDIT_V3, "Edit launcher structure with atomic layout batches", "Everything launcher.edit.v2 permits, plus atomic layout batches with frecency_layout_apply (mandatory revision CAS, dry-run diff, undo journal). Each batch operation is re-checked against its own command grant at execution, so this bundle is the documented superset that makes batches usable. launcher.edit and launcher.edit.v2 are unchanged and do not include layout batches.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate",
            "frecency_page_manage", "frecency_widget_manage", "frecency_theme_apply", "frecency_provider_manage",
            "frecency_add_widget", "frecency_grid_set", "frecency_widget_move", "frecency_widget_resize", "frecency_select_page",
            "frecency_chrome_get", "frecency_chrome_set", "frecency_layout_apply"),
        grant(PERMISSION_APPS_READ_V2, "Read installed apps and intent catalogue", "Everything apps.read permits, plus the read-only intent catalogue of exported activities, deep links and shortcuts with frecency_intent_catalogue. The catalogue is discovery data only; launching arbitrary exported activities is not granted. apps.read itself is unchanged.",
            "frecency_app_catalogue", "frecency_app_icon", "frecency_package_info", "frecency_intent_catalogue"),
        grant(PERMISSION_EVENTS_READ_V2, "Read the change feed", "Read the durable change feed through named consumers: journal status, journal read, consumer read, ack, list and forget, restricted to journal-always metadata event types (configChanged, packageChanged, appLaunched, agentCardPosted, agentCardAction). Payloads carry revisions, counts, package names and card ids only, never config or card content. events.read is the legacy epoch and never receives the new feed types; holding both epochs reads the full journal. Consumers are actor-namespaced.",
            "frecency_event_journal_status", "frecency_event_journal_read", "frecency_event_consumer_read",
            "frecency_event_consumer_ack", "frecency_event_consumers_list", "frecency_event_consumer_forget"),
        grant(PERMISSION_AGENT_CARDS_POST, "Post proactive agent cards", "Post, list and manage your own structured home cards with frecency_agent_card_post, frecency_agent_cards_list and frecency_agent_card_manage. Cards are bounded plain-text data with allowlisted actions, subject to owner quiet-hours, priority, expiry and anti-spam policy. Other actors cards and the card policy are not included.",
            "frecency_agent_card_post", "frecency_agent_cards_list", "frecency_agent_card_manage"),
        grant(PERMISSION_LAUNCHER_READ_V3, "Read launcher structure, chrome and frecency config", "Everything launcher.read.v2 permits, plus reading the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with frecency_frecency_get. Hidden-app existence is sensitive: launcher.read and launcher.read.v2 do not include it.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate", "frecency_chrome_get", "frecency_frecency_get"),
        grant(PERMISSION_LAUNCHER_EDIT_V4, "Edit launcher structure, chrome, layout batches and frecency", "Everything launcher.edit.v3 permits, plus reading and updating the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with frecency_frecency_get and frecency_frecency_update. launcher.edit, launcher.edit.v2 and launcher.edit.v3 are unchanged and do not include frecency access.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate",
            "frecency_page_manage", "frecency_widget_manage", "frecency_theme_apply", "frecency_provider_manage",
            "frecency_add_widget", "frecency_grid_set", "frecency_widget_move", "frecency_widget_resize", "frecency_select_page",
            "frecency_chrome_get", "frecency_chrome_set", "frecency_layout_apply",
            "frecency_frecency_get", "frecency_frecency_update"),
        grant(PERMISSION_APPS_READ_V3, "Read installed apps, intent catalogue, frecency explain and usage analytics", "Everything apps.read.v2 permits, plus per-app frecency score breakdowns with frecency_frecency_explain, aggregate usage analytics with frecency_usage_analytics, app catalogue sort=frecency, and catalogue/explain/analytics includeHidden. Usage-derived behaviour data and hidden-app existence are sensitive: apps.read and apps.read.v2 do not include them. Analytics are aggregates only; no raw usage events are returned.",
            "frecency_app_catalogue", "frecency_app_icon", "frecency_package_info", "frecency_intent_catalogue",
            "frecency_frecency_explain", "frecency_usage_analytics"),
        grant(PERMISSION_LAUNCHER_READ_V4, "Read launcher structure, chrome, frecency, gestures, search providers, profiles", "Everything launcher.read.v3 permits, plus reading gesture mappings, the search provider registry (provider kinds, order, privacy classes and custom action titles; file roots and the web template are redacted for bundle holders) and layout profiles. Search query/execute are not included.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate", "frecency_chrome_get", "frecency_frecency_get",
            "frecency_gestures_get", "frecency_search_providers_get", "frecency_profiles_list"),
        grant(PERMISSION_LAUNCHER_EDIT_V5, "Edit launcher structure, gestures, search providers, profiles", "Everything launcher.edit.v4 permits, plus reading and updating gesture mappings, the search provider registry and layout profiles (including switching). This bundle does not reach DND or search execution: authoring a toggleDnd gesture additionally needs explicit command.dndSet, and writing custom search actions, file roots or the web template additionally needs explicit command.searchProvidersUpdate plus command.searchProviderExecute. DND set and search query/execute are not included. launcher.edit through launcher.edit.v4 are unchanged.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue", "frecency_app_catalogue", "frecency_config_validate",
            "frecency_page_manage", "frecency_widget_manage", "frecency_theme_apply", "frecency_provider_manage",
            "frecency_add_widget", "frecency_grid_set", "frecency_widget_move", "frecency_widget_resize", "frecency_select_page",
            "frecency_chrome_get", "frecency_chrome_set", "frecency_layout_apply",
            "frecency_frecency_get", "frecency_frecency_update",
            "frecency_gestures_get", "frecency_gestures_update",
            "frecency_search_providers_get", "frecency_search_providers_update",
            "frecency_profiles_list", "frecency_profile_switch", "frecency_profiles_update"),
        grant(PERMISSION_DEVICE_READ_V2, "Read device measurements and Do Not Disturb state", "Everything device.read permits, plus reading the Do Not Disturb interruption filter and whether notification-policy access is granted, with frecency_dnd_get. Setting DND is not included; it needs the explicit command.dndSet grant and owner-granted notification-policy access.",
            "frecency_device_state", "frecency_dnd_get"),
        grant(PERMISSION_EVENTS_READ_V3, "Read the change feed including profile changes", "Everything events.read.v2 permits, plus profileChanged journal-always metadata (profile id, actor and reason only). events.read and events.read.v2 never receive the T4 types; holding legacy plus v2 plus v3 reads the full journal.",
            "frecency_event_journal_status", "frecency_event_journal_read", "frecency_event_consumer_read",
            "frecency_event_consumer_ack", "frecency_event_consumers_list", "frecency_event_consumer_forget"),
        grant(PERMISSION_APPS_READ_V4, "Read installed apps, intent catalogue, frecency, roles and app shortcuts", "Everything apps.read.v3 permits, plus role holder state with frecency_roles_list and the launcher shortcut catalogue with frecency_app_shortcuts (shortcut-host permission required; hidden apps excluded without hidden authority). Shortcut labels are app-supplied text. Launching or pinning shortcuts is not included. apps.read through apps.read.v3 are unchanged.",
            "frecency_app_catalogue", "frecency_app_icon", "frecency_package_info", "frecency_intent_catalogue",
            "frecency_frecency_explain", "frecency_usage_analytics",
            "frecency_roles_list", "frecency_app_shortcuts"),
        grant(PERMISSION_APPS_LAUNCH_V2, "Open apps and launch app shortcuts", "Everything apps.launch permits, plus launching one app shortcut with frecency_shortcut_launch (shortcut-host permission required, hidden authority re-checked). Pinning shortcuts and requesting roles are not included. apps.launch itself is unchanged.",
            "frecency_app_catalogue", "frecency_app_icon", "frecency_package_info", "frecency_launch_app",
            "frecency_shortcut_launch"),
        grant(PERMISSION_FILES_READ_V2, "Read indexed file metadata", "Read file-index status and search the metadata-only file index with frecency_search_query/frecency_search_read collection=files (name, path, size, modified time; never contents). Roots are owner-enrolled on the phone. Owner search collections, raw file reads and index rebuild are not included; files.read and search.read are unchanged and do not include the index.", "frecency_file_index_status", "frecency_search_query", "frecency_search_read"),
        grant(PERMISSION_LIFECYCLE_READ, "Read lifecycle health", "Read listener/watchdog health with frecency_lifecycle_status. Listener heal and token lifecycle need explicit command grants. No existing bundle gains lifecycle access.",
            "frecency_lifecycle_status"),
        grant(PERMISSION_LAUNCHER_READ_V5, "Read launcher structure and settings", "Everything launcher.read.v4 permits, plus logging, limits, appearance (widgetDefault/background scopes) and control-ports reads. Appearance scope=themeFile is explicit-grant only and never bundle authority. launcher.read.v4 and earlier are unchanged.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue",
            "frecency_app_catalogue", "frecency_config_validate", "frecency_chrome_get", "frecency_frecency_get",
            "frecency_gestures_get", "frecency_search_providers_get", "frecency_profiles_list",
            "frecency_logging_get", "frecency_limits_get", "frecency_appearance_get", "frecency_control_ports_get"),
        grant(PERMISSION_LAUNCHER_EDIT_V6, "Edit launcher structure and settings", "Everything launcher.edit.v5 permits, plus the launcher.read.v5 settings reads and logging/appearance (widgetDefault/background) writes with hard caps. Limits set, control-ports set, tsnet set and theme-file write are not included. launcher.edit.v5 and earlier are unchanged.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue",
            "frecency_app_catalogue", "frecency_config_validate", "frecency_page_manage", "frecency_widget_manage",
            "frecency_theme_apply", "frecency_provider_manage", "frecency_add_widget", "frecency_grid_set",
            "frecency_widget_move", "frecency_widget_resize", "frecency_select_page", "frecency_chrome_get",
            "frecency_chrome_set", "frecency_layout_apply", "frecency_frecency_get", "frecency_frecency_update",
            "frecency_gestures_get", "frecency_gestures_update", "frecency_search_providers_get", "frecency_search_providers_update",
            "frecency_profiles_list", "frecency_profile_switch", "frecency_profiles_update", "frecency_logging_get", "frecency_limits_get",
            "frecency_appearance_get", "frecency_control_ports_get", "frecency_logging_set", "frecency_appearance_set"),
        grant(PERMISSION_LAUNCHER_READ_V6, "Read launcher structure, settings and app categories", "Everything launcher.read.v5 permits, plus reading app categories and ungrouped apps with frecency_categories_list and membership suggestions with frecency_category_suggest. Editing categories is not included. launcher.read.v5 and earlier are unchanged.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue",
            "frecency_app_catalogue", "frecency_config_validate", "frecency_chrome_get", "frecency_frecency_get",
            "frecency_gestures_get", "frecency_search_providers_get", "frecency_profiles_list",
            "frecency_logging_get", "frecency_limits_get", "frecency_appearance_get", "frecency_control_ports_get",
            "frecency_categories_list", "frecency_category_suggest"),
        grant(PERMISSION_LAUNCHER_EDIT_V7, "Edit launcher structure, settings and app categories", "Everything launcher.edit.v6 permits, plus reading app categories, membership suggestions, and proposing category memberships with frecency_category_manage action=propose for the owner to apply in Review suggestions. It no longer creates, renames, deletes, assigns or unassigns categories directly; that needs the owner or an explicit command.categoryManage.action.* grant. launcher.edit.v6 and earlier are unchanged.",
            "frecency_home_get", "frecency_widget_get", "frecency_launcher_catalogue", "frecency_provider_catalogue",
            "frecency_app_catalogue", "frecency_config_validate", "frecency_page_manage", "frecency_widget_manage",
            "frecency_theme_apply", "frecency_provider_manage", "frecency_add_widget", "frecency_grid_set",
            "frecency_widget_move", "frecency_widget_resize", "frecency_select_page", "frecency_chrome_get",
            "frecency_chrome_set", "frecency_layout_apply", "frecency_frecency_get", "frecency_frecency_update",
            "frecency_gestures_get", "frecency_gestures_update", "frecency_search_providers_get", "frecency_search_providers_update",
            "frecency_profiles_list", "frecency_profile_switch", "frecency_profiles_update", "frecency_logging_get", "frecency_limits_get",
            "frecency_appearance_get", "frecency_control_ports_get", "frecency_logging_set", "frecency_appearance_set",
            "frecency_categories_list", "frecency_category_suggest", "frecency_category_manage"),
        grant(PERMISSION_DIAGNOSTICS_READ, "Read diagnostics", "Redacted launcher log tail, crash logs, tsnet status (never the auth URL), listener status and the diagnostics bundle. Existing logs.read/lifecycle.read holders gain nothing.",
            "frecency_launcher_logs_tail", "frecency_crash_logs", "frecency_tsnet_status",
            "frecency_listener_status", "frecency_diagnostics_bundle"),
        grant(PERMISSION_LAUNCHER_SAFE_MODE, "Restart into safe mode", "Restart Frecency into safe mode only (restart with safeMode true). Does not permit a plain restart, leaving safe mode, or any other operation; a plain restart needs the explicit command.restart grant.",
            "frecency_restart"),
    )
    val GRANTS: List<Grant> by lazy { BASE_GRANTS + DikcizRemoteCapabilities.entries.map { it.grant() } }
    val PERMISSION_IDS: Set<String> by lazy { GRANTS.map { it.id }.toSet() }
    private const val MAXIMUM_PERMISSION_COUNT = 4096
    private val BASE_TOOLS = setOf(
        "frecency_device_info", "frecency_control_status", "frecency_native_data_status", "frecency_remote_auth_status",
        "frecency_remote_access_info", "frecency_search_query", "frecency_search_read", "frecency_search_collections",
    )
    private val CONTACT_RESOURCES = setOf("contacts", "phones", "emails", "rawContacts", "contactData")
    private val CALENDAR_RESOURCES = setOf("calendars", "calendarEvents", "calendarInstances", "calendarReminders")
    private val PROVIDER_WRITE_OPERATIONS = listOf("create", "update", "delete")

    val DEFINITIONS = listOf(
        DikcizNativeCommands.Definition(TYPE_INFO, "frecency_remote_access_info",
            "Read the verified caller identity, effective grants, expiresAt and requestsPerMinute. Local owner bindings need no bearer token. Does not return credentials or verifiers.", emptyMap()),
        DikcizNativeCommands.Definition(TYPE_TOKENS, "frecency_remote_tokens",
            "Remote access-token administration. Explicit command/action grants can delegate these operations. Creating/updating/rotating credentials can confer full owner authority. catalog lists finite permission grants. list returns metadata; create requires name and permissions and returns its generated token once. update requires id and optional name/permissions/enabled/expiry/rate rules; rotate requires id and returns a replacement token once, invalidating the previous secret immediately; revoke requires id. selfDisable takes no id and no grant: any authenticated token disables only itself (descendants effectively disabled, owner can re-enable); the owner password pauses all remote access. Optional expiresAt is epoch milliseconds (0 means none), requestsPerMinute is 0..10000 (0 means unlimited). Authentication must be enabled before a remote caller creates tokens; the phone owner may administer tokens while paused. Pausing authentication (remoteAuthDisable / MCP tile) keeps every token intact and refuses all remote callers until resumed; only clearing authentication on the phone requires revoking tokens first. Local owner bindings, full-owner credentials and explicit remoteTokens operation grants can administer tokens.",
            mapOf(
                KEY_ACTION to text(16).put("enum", JSONArray(listOf(ACTION_CATALOG, ACTION_LIST, ACTION_CREATE, ACTION_UPDATE, ACTION_REVOKE, ACTION_ROTATE, ACTION_SELF_DISABLE))),
                KEY_ID to text(ID_CHARACTERS).put("pattern", "^[a-f0-9]{16}$"),
                KEY_NAME to text(MAXIMUM_NAME_CHARACTERS).put("minLength", 1),
                KEY_PERMISSIONS to JSONObject().put(KEY_TYPE, "array").put("minItems", 1).put("maxItems", MAXIMUM_PERMISSION_COUNT)
                    .put("uniqueItems", true).put("items", text(256).put("description", "Exact known grant ID from remoteTokens catalog.")),
                KEY_ENABLED to JSONObject().put(KEY_TYPE, "boolean"),
            ) + DikcizTokenRules.FIELDS, setOf(KEY_ACTION), readOnly = false),
    )

    fun catalogue() = JSONArray(catalogueDocument.toString())

    /**
     * Named/bundle grants only (owner, launcher.read.v*, files.read,
     * ...): the catalogue() entries that are not explicit
     * command.* operation grants, with tools derived via permits()
     * exactly as catalogue() derives them. Exported owner-only via
     * frecency://grants/named and server/discover (T2-1, v4 B5) so
     * discovery no longer needs the repo grant dump.
     */
    fun namedGrants(): JSONArray {
        val named = JSONArray()
        val all = catalogue()
        for (index in 0 until all.length()) {
            val grant = all.getJSONObject(index)
            if (!grant.getString(KEY_ID).startsWith("command.")) {
                named.put(grant)
            }
        }
        return named
    }

    /** Tools every authenticated caller may use without a grant. */
    fun baseTools(): JSONArray = JSONArray(BASE_TOOLS.sorted())

    private val catalogueDocument by lazy { JSONArray(GRANTS.map { grant ->
        val access = DikcizRemoteAccess("catalogue", "Grant definition", setOf(grant.id)) { true }
        val tools = if (grant.id.startsWith("command.")) grant.tools else
            DikcizMcpControlPlane.TOOL_COMMANDS.filter { (_, type) ->
                // selfDisable makes remoteTokens visible to every
                // token; no bundle grant gains the tool thereby.
                type != TYPE_TOKENS && permits(access, type, null)
            }.keys
        val expandedBaseline = if (grant.id == SEARCH_READ) setOf("frecency_search_read", "frecency_search_query") else emptySet()
        JSONObject().put(KEY_ID, grant.id).put("title", grant.title).put("description", grant.description)
            .put("tools", JSONArray((tools - BASE_TOOLS + expandedBaseline).sorted()))
    }) }

    fun validate(request: JSONObject) {
        val action = request.optString(KEY_ACTION)
        val fields = when (action) {
            ACTION_CATALOG, ACTION_LIST, ACTION_SELF_DISABLE -> setOf(KEY_ACTION)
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

    /** Result of parsing grants from a stored token record. */
    data class StoredPermissions(
        val kept: Set<String>,
        val dropped: List<String>,
    )

    /**
     * Stored-record grant parsing (upgrade path): grants removed by
     * a newer build (e.g. the 0.53 excision) are dropped inertly
     * instead of invalidating the whole auth record and every other
     * token with it. Structural corruption still fails: non-string
     * entries, an oversized list, or owner mixed with other known
     * grants. An empty [StoredPermissions.kept] is the caller's
     * signal to keep the token disabled; it must never resolve,
     * because base tools need no grant. Create/update requests keep
     * using the strict [permissionSet].
     */
    fun storedPermissionSet(array: JSONArray): StoredPermissions {
        val values = (0 until array.length()).map {
            array.opt(it) as? String
                ?: DikcizNativeCommands.invalid("Invalid permission grant")
        }
        if (values.size > MAXIMUM_PERMISSION_COUNT) {
            DikcizNativeCommands.invalid("Invalid permission grant")
        }
        val kept = values.filter { it in PERMISSION_IDS }.toSet()
        if (OWNER in kept && kept.size != 1) {
            DikcizNativeCommands.invalid("Choose unique known grants; owner must be selected alone")
        }
        val dropped = values.filter { it !in PERMISSION_IDS }
            .distinct().sorted()
        return StoredPermissions(kept, dropped)
    }

    fun resources(access: DikcizRemoteAccess, write: Boolean): Set<String> = buildSet {
        if ((if (write) PERMISSION_CONTACTS_WRITE else PERMISSION_CONTACTS_READ) in access.permissions) {
            addAll(if (write) setOf("rawContacts", "contactData") else CONTACT_RESOURCES)
        }
        if ((if (write) PERMISSION_CALENDAR_WRITE else PERMISSION_CALENDAR_READ) in access.permissions) addAll(CALENDAR_RESOURCES)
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
        // Self-disable kill switch: any authenticated token may
        // disable only itself, with no grant. It subtracts the
        // caller's own authority and nothing else; the caller is
        // taken from the verified credential, never a request id.
        // A null request is catalogue visibility for that one
        // action (filterCatalogue restricts the schema to it).
        if (type == TYPE_TOKENS &&
            (request == null ||
                request.optString(KEY_ACTION) == ACTION_SELF_DISABLE)
        ) {
            return true
        }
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
        // Lifecycle administration is owner-only (no such types
        // remain after 0.53; kept as a fail-closed guard).
        if (type in DikcizLifecycle.OWNER_ONLY_TYPES) return false
        // Settings tranche: sensitive rows (limitsSet, controlPortsSet,
        // tsnetSet) are owner-only; explicit
        // grants are inert for scoped tokens.
        if (type in DikcizSettingsPolicy.OWNER_ONLY_SETTINGS_TYPES) return false
        // 0.102.0: pausing/resuming remote auth is owner-only.
        // Pause keeps tokens and refuses everyone, and resume
        // is phone-only while paused, so a scoped token holding
        // command.remoteAuthDisable could otherwise lock the
        // owner and every other token out until physical phone
        // access. Explicit grants are inert for scoped tokens.
        if (type in setOf("remoteAuthEnable", "remoteAuthDisable")) return false
        // Appearance scope guard (get and set): themeFile, mode
        // and drawer are never bundle authority (O1=B, D3: the
        // launcher.read.v5/v6 and launcher.edit.v6/v7 descriptions
        // promise only widgetDefault/background, so those four
        // grants must not reach mode/drawer). Only an explicit
        // command.appearance* grant (all-operations or
        // .scope.<scope>) passes; a null request is catalogue
        // visibility for the bundle scopes. Full-owner tokens are
        // unaffected (isOwner returns above).
        if (type in setOf("appearanceGet", "appearanceSet") &&
            request?.optString("scope") in
            setOf("themeFile", "mode", "drawer")
        ) {
            return DikcizRemoteCapabilities.permits(access, type, request)
        }
        // C4 (O3): categoryManage direct writes are no
        // longer bundle authority. A limited token holding
        // launcher.edit.v7 may propose (action=propose, via
        // the bundle check below); create, rename, delete,
        // assign and unassign need an explicit
        // command.categoryManage.action.* grant. A null
        // request is catalogue visibility for propose.
        // Full-owner tokens returned above.
        if (type == "categoryManage" && request != null &&
            request.optString(KEY_ACTION) != "propose"
        ) {
            return DikcizRemoteCapabilities.permits(
                access, type, request,
            )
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
        if (tool == "frecency_restart") {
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
        if (tool == "frecency_app_catalogue" && request != null) {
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
        if (tool in setOf("frecency_frecency_explain", "frecency_usage_analytics") &&
            request?.optBoolean("includeHidden") == true &&
            !maySeeHiddenRemote(access)
        ) return false
        if (DikcizRemoteCapabilities.permits(access, type, request)) return true
        val general = tool in BASE_TOOLS || BASE_GRANTS.any { it.id in access.permissions && tool in it.tools }
        return when (tool) {
            "frecency_content_query" -> resources(access, false).let { it.isNotEmpty() && (request == null || request.optString("resource") in it) }
            "frecency_content_write" -> resources(access, true).let { it.isNotEmpty() && (request == null || request.optString("resource") in it) }
            "frecency_content_batch" -> resources(access, true).let { allowed ->
                allowed.isNotEmpty() && (request == null || request.optJSONArray("operations")?.let { operations ->
                    (0 until operations.length()).all { operations.optJSONObject(it)?.optString("resource") in allowed }
                } == true)
            }
            "frecency_accessibility_action" -> general && (request == null ||
                DikcizAccessibilityNodeAction.fromPersistedValue(request.optString(KEY_ACTION))?.usesClipboard != true)
            "frecency_app_action" -> (PERMISSION_APPS_LAUNCH in access.permissions ||
                PERMISSION_APPS_LAUNCH_V2 in access.permissions) &&
                (request == null || request.optString(KEY_ACTION) in APP_ACTIONS)
            "frecency_file_manage" -> PERMISSION_FILES_READ in access.permissions && (request == null || request.optString(KEY_ACTION) in FILE_ACTIONS)
            "frecency_search_query", "frecency_search_read" -> request == null || request.optString("collection", DOCS_COLLECTION) in setOf(DOCS_COLLECTION, TOOLS_COLLECTION) || SEARCH_READ in access.permissions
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
            "frecency_restart" ->
                if (request?.optBoolean("safeMode") == true &&
                    PERMISSION_LAUNCHER_SAFE_MODE in access.permissions
                ) PERMISSION_LAUNCHER_SAFE_MODE else null
            "frecency_content_query" -> resourceBundle(access, request?.optString("resource"), false)
            "frecency_content_write" -> resourceBundle(access, request?.optString("resource"), true)
            "frecency_content_batch" -> {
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
            "frecency_app_catalogue" -> when {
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
            "frecency_app_action" -> when {
                PERMISSION_APPS_LAUNCH_V2 in access.permissions ->
                    PERMISSION_APPS_LAUNCH_V2
                PERMISSION_APPS_LAUNCH in access.permissions ->
                    PERMISSION_APPS_LAUNCH
                else -> null
            }
            "frecency_file_manage" ->
                if (PERMISSION_FILES_READ in access.permissions) PERMISSION_FILES_READ else null
            "frecency_search_query", "frecency_search_read" ->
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
        )
        return candidates.firstOrNull { (id, resources) ->
            id in access.permissions && (resource == null || resource in resources) &&
                (!write || id.endsWith(".write"))
        }?.first
    }

    fun filterCatalogue(document: JSONObject, access: DikcizRemoteAccess?): JSONObject {
        // Null is the documented local/owner path; a non-null
        // access must still be current even for the owner, so a
        // just-revoked owner token cannot list the full catalogue
        // through the revocation race (review B-3).
        if (access == null) return document
        access.requireCurrent()
        if (access.isOwner) return document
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
                "frecency_content_query" -> properties.getJSONObject("resource").put("enum", JSONArray(resources(access, false).sorted()))
                "frecency_content_write" -> properties.getJSONObject("resource").put("enum", JSONArray(resources(access, true).sorted()))
                "frecency_content_batch" -> properties.getJSONObject("operations").getJSONObject("items")
                    .getJSONObject("properties").getJSONObject("resource").put("enum", JSONArray(resources(access, true).sorted()))
                "frecency_accessibility_action" -> properties.getJSONObject(KEY_ACTION).put("enum", JSONArray(
                    DikcizAccessibilityNodeAction.entries.filterNot { it.usesClipboard }.map { it.persistedValue },
                ))
                "frecency_app_action" -> properties.getJSONObject(KEY_ACTION).put("enum", JSONArray(APP_ACTIONS.sorted()))
                "frecency_file_manage" -> properties.getJSONObject(KEY_ACTION).put("enum", JSONArray(FILE_ACTIONS.sorted()))
            }
            if (tool.getString(KEY_NAME) == "frecency_app_catalogue") {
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
            if (!explicit && name == "frecency_file_manage") {
                tool.getJSONObject("annotations").put("readOnlyHint", true).put("destructiveHint", false)
                tool.put("description", "Read file metadata or search accessible files. Only stat and search are permitted by this token. Protected credential paths remain inaccessible.")
            }
            if (!explicit && name == "frecency_remote_tokens") {
                // Visible only for the self-disable kill switch:
                // do not advertise administration this token
                // cannot use.
                val keep = properties.keys().asSequence()
                    .filter { it != KEY_ACTION }.toList()
                keep.forEach(properties::remove)
                properties.getJSONObject(KEY_ACTION)
                    .put("enum", JSONArray(listOf(ACTION_SELF_DISABLE)))
                tool.put(
                    "description",
                    "Disable your own access token (action selfDisable, no arguments). " +
                        "Descendants are effectively disabled; the owner can re-enable. " +
                        "Token administration needs an explicit grant this token does not hold.",
                )
            }
            if (!explicit && type == "categoryManage" &&
                PERMISSION_LAUNCHER_EDIT_V7 in access.permissions
            ) {
                // C4: do not advertise direct writes this
                // bundle no longer permits.
                properties.getJSONObject(KEY_ACTION)
                    .put("enum", JSONArray(listOf("propose")))
                tool.put(
                    "description",
                    "Propose category memberships for the owner " +
                        "to apply in Review suggestions " +
                        "(action=propose only: categoryId for an " +
                        "existing category or title for a new " +
                        "one, plus proposals of {component, " +
                        "reason}). Proposing changes nothing by " +
                        "itself. Direct create, rename, delete, " +
                        "assign and unassign need the owner or " +
                        "an explicit " +
                        "command.categoryManage.action.* grant.",
                )
            }
            if (name == "frecency_restart" && PERMISSION_LAUNCHER_SAFE_MODE in access.permissions &&
                !DikcizRemoteCapabilities.permits(access, type, JSONObject())
            ) {
                tool.put("description", "Restart Frecency into safe mode. This token permits safeMode true only; a plain restart is denied. Reconnect and verify safeMode through frecency_control_status.")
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
        }
        return result
    }
    /**
     * Result/schema filter facets for one registry cell (B3): everything
     * filterResult/filterCatalogue lets this access see or learn beyond
     * the bare permits() verdict for the cell. Attenuation requires the
     * child's facets to be a subset of the parent's. Standard-class cells
     * have no facets; adding a filter means changing the cell's class,
     * which the security snapshot treats as widening.
     */
    fun capabilityFacets(access: DikcizRemoteAccess, cell: DikcizCommandCell): Set<String> {
        if (access.isOwner) return setOf("owner")
        val facets = mutableSetOf<String>()
        when (cell.resultFilterClass) {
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
                if (cell.type == "restart" &&
                    PERMISSION_LAUNCHER_SAFE_MODE in access.permissions &&
                    !DikcizRemoteCapabilities.permits(access, cell.type, JSONObject())
                ) facets += "schema:restartSafeModeOnly"
            }
        }
        return facets
    }

    private fun text(maximum: Int) = JSONObject().put(KEY_TYPE, "string").put("maxLength", maximum)
    private val APP_ACTIONS = setOf("launch", "appInfo")
    private val FILE_ACTIONS = setOf("stat", "search")
}
