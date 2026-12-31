---
title: "Token permission reference"
description: "Look up every named token grant and exact command, action and resource selector, including broad authority, validation and access errors."
permalink: /token-permissions/
nav_order: 2
parent: "Remote control"
---

# Token permission reference

<!-- Regenerate with make dikciz-permission-docs from installed discovery. -->

Every current remote grant is listed below. Grant IDs are exact and case-sensitive. Existing named grants remain compatible; command grants add explicit operation/action/resource access. HTTP, WebSocket and MCP share discovery and enforcement. Android permissions are separate. See [token setup](remote-access-tokens.md) and the [developer manual](developer-manual.md).

## Scope rules

Grants are additive alternatives. A broad grant is not narrowed by adding a narrower one. owner must be selected alone. command.<type> allows every accepted argument of that command. Suffixes such as .action.stat and .resource.contacts require those exact explicit selector values. Combined resource/action suffixes require both. Other required parameters and validation still apply. Invalid direct calls fail before Android permission prompts or effects.

Operation scopes apply across the device, not to a particular file path, package, app ID, session unless that operation explicitly enforces such ownership. Explicit launcher UI-action grants can reach Frecency settings; ui.control remains restricted to other apps. File writes/moves/copies into watched source or configuration can reload executable code. Script invocation, shell, intents, configuration changes and credential administration can confer broad owner-equivalent authority. Jobs additionally require the nested command's grants and enforce caller ownership of records.

Basic device/control/authentication status, self access information and packaged documentation/tool search remain available to valid authenticated clients. These baseline tools do not grant phone mutations or owner search collections. Local owner bindings do not use a bearer token. Read-only actors independently reject mutations. Existing events.read receives the shared event feed; granting a journal command does not enable live WebSocket broadcasts.

## Named feature grants

| Grant | Name | Definition | MCP operations |
| --- | --- | --- | --- |
| `owner` | Full owner access | All operations, including shell, configuration and access-token administration. | All operations |
| `contacts.read` | Read contacts | Read contacts, phone numbers, email addresses and contact data. | [frecency_content_query](command-reference.md#frecency_content_query) |
| `contacts.write` | Edit contacts | Create, change or delete contact records. Does not grant contact reads. | [frecency_content_batch](command-reference.md#frecency_content_batch), [frecency_content_write](command-reference.md#frecency_content_write) |
| `calendar.read` | Read calendars | Read calendars, agenda entries and reminders. | [frecency_content_query](command-reference.md#frecency_content_query) |
| `calendar.write` | Edit calendars | Create, change or delete calendar records. | [frecency_content_batch](command-reference.md#frecency_content_batch), [frecency_content_write](command-reference.md#frecency_content_write) |
| `screen.capture` | Capture screenshots | Read screenshots of the launcher and other visible apps. | [frecency_display_screenshot](command-reference.md#frecency_display_screenshot), [frecency_screenshot](command-reference.md#frecency_screenshot) |
| `ui.read` | Read UI components | Read visible launcher and Accessibility structures, text and semantic IDs. | [frecency_accessibility_snapshot](command-reference.md#frecency_accessibility_snapshot), [frecency_find](command-reference.md#frecency_find), [frecency_snapshot](command-reference.md#frecency_snapshot), [frecency_ui_dump](command-reference.md#frecency_ui_dump), [frecency_wait_for](command-reference.md#frecency_wait_for) |
| `ui.control` | Read and control other apps | Broad UI authority, including actions such as messaging inside other apps. Does not permit changing Frecency itself. | [frecency_accessibility_action](command-reference.md#frecency_accessibility_action), [frecency_accessibility_snapshot](command-reference.md#frecency_accessibility_snapshot), [frecency_find](command-reference.md#frecency_find), [frecency_snapshot](command-reference.md#frecency_snapshot), [frecency_ui_dump](command-reference.md#frecency_ui_dump), [frecency_wait_for](command-reference.md#frecency_wait_for) |
| `apps.read` | Read installed apps | Read launchable apps, icons and package metadata. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_app_icon](command-reference.md#frecency_app_icon), [frecency_package_info](command-reference.md#frecency_package_info) |
| `apps.launch` | Open apps | Read app metadata, open apps and show their Android app-info screen. | [frecency_app_action](command-reference.md#frecency_app_action), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_app_icon](command-reference.md#frecency_app_icon), [frecency_launch_app](command-reference.md#frecency_launch_app), [frecency_package_info](command-reference.md#frecency_package_info) |
| `device.read` | Read device measurements | Read battery, memory/storage and device state. | [frecency_device_state](command-reference.md#frecency_device_state) |
| `notifications.read` | Read notifications | Read notification contents and action metadata. | [frecency_notifications_list](command-reference.md#frecency_notifications_list) |
| `notifications.control` | Act on notifications | Read notifications, dismiss, snooze and send inline replies, which can send messages. | [frecency_notification_manage](command-reference.md#frecency_notification_manage), [frecency_notifications_list](command-reference.md#frecency_notifications_list) |
| `files.read` | Read files | Read and search all files Frecency can access, excluding protected credentials. | [frecency_file_list](command-reference.md#frecency_file_list), [frecency_file_manage](command-reference.md#frecency_file_manage), [frecency_file_read](command-reference.md#frecency_file_read) |
| `logs.read` | Read logs (legacy) | Legacy grant for the removed script-log snapshot (0.97.0); inert. Use diagnostics.read for the redacted launcher log tail. |  |
| `events.read` | Read legacy automation events | Read dispatched event history and live launcher broadcasts from the legacy grant epoch, including payloads from every permitted Android source. Does not include T2 change-feed types (configChanged, appLaunched, agentCardPosted, agentCardAction) live or in the journal; those need events.read.v2. Holding both epochs reads the full journal. | [frecency_event_journal_read](command-reference.md#frecency_event_journal_read), [frecency_event_journal_status](command-reference.md#frecency_event_journal_status) |
| `search.read` | Read owner search collections | Read explicitly indexed owner text in every custom search collection. | [frecency_search_query](command-reference.md#frecency_search_query), [frecency_search_read](command-reference.md#frecency_search_read) |
| `search.write` | Edit owner search collections | Upsert, remove or clear custom indexes. Built-in documentation and tools remain protected. | [frecency_search_index](command-reference.md#frecency_search_index) |
| `launcher.read` | Read launcher structure | Read the page map, individual widgets, the launcher catalogue (widget packages, themes, fonts, wallpapers), the Android provider-widget catalogue and the app catalogue, and dry-run validate a configuration document. Does not read the full configuration document, screenshots or the semantic UI tree. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_widget_get](command-reference.md#frecency_widget_get) |
| `launcher.edit` | Edit launcher structure | Everything launcher.read permits, plus page management (create, delete, rename, move, lock, set home), widget management (delete, patch, save HTML widgets to the library), adding/moving/resizing widgets, grid changes, page selection, theme application and provider-widget add/reconfigure. Provider add may ask the phone owner to approve binding or configuration. Does not permit configuration replace/seed/reset, tap or other UI injection, shell, app uninstall or other app actions, restart or safe-mode entry; those need their own explicit grants. | [frecency_add_widget](command-reference.md#frecency_add_widget), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_grid_set](command-reference.md#frecency_grid_set), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_page_manage](command-reference.md#frecency_page_manage), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_provider_manage](command-reference.md#frecency_provider_manage), [frecency_select_page](command-reference.md#frecency_select_page), [frecency_theme_apply](command-reference.md#frecency_theme_apply), [frecency_widget_get](command-reference.md#frecency_widget_get), [frecency_widget_manage](command-reference.md#frecency_widget_manage), [frecency_widget_move](command-reference.md#frecency_widget_move), [frecency_widget_resize](command-reference.md#frecency_widget_resize) |
| `launcher.read.v2` | Read launcher structure and chrome | Everything launcher.read permits, plus reading the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with frecency_chrome_get. The chrome read returns configuration only, never the dock app list or usage data. launcher.read itself is unchanged and does not include the chrome read. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_widget_get](command-reference.md#frecency_widget_get) |
| `launcher.edit.v2` | Edit launcher structure and chrome | Everything launcher.edit permits, plus reading and setting the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with frecency_chrome_get and frecency_chrome_set. launcher.edit itself is unchanged and does not include chrome access; those need this bundle or the explicit command.chromeGet and command.chromeSet grants. | [frecency_add_widget](command-reference.md#frecency_add_widget), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_chrome_set](command-reference.md#frecency_chrome_set), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_grid_set](command-reference.md#frecency_grid_set), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_page_manage](command-reference.md#frecency_page_manage), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_provider_manage](command-reference.md#frecency_provider_manage), [frecency_select_page](command-reference.md#frecency_select_page), [frecency_theme_apply](command-reference.md#frecency_theme_apply), [frecency_widget_get](command-reference.md#frecency_widget_get), [frecency_widget_manage](command-reference.md#frecency_widget_manage), [frecency_widget_move](command-reference.md#frecency_widget_move), [frecency_widget_resize](command-reference.md#frecency_widget_resize) |
| `launcher.edit.v3` | Edit launcher structure with atomic layout batches | Everything launcher.edit.v2 permits, plus atomic layout batches with frecency_layout_apply (mandatory revision CAS, dry-run diff, undo journal). Each batch operation is re-checked against its own command grant at execution, so this bundle is the documented superset that makes batches usable. launcher.edit and launcher.edit.v2 are unchanged and do not include layout batches. | [frecency_add_widget](command-reference.md#frecency_add_widget), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_chrome_set](command-reference.md#frecency_chrome_set), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_grid_set](command-reference.md#frecency_grid_set), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_layout_apply](command-reference.md#frecency_layout_apply), [frecency_page_manage](command-reference.md#frecency_page_manage), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_provider_manage](command-reference.md#frecency_provider_manage), [frecency_select_page](command-reference.md#frecency_select_page), [frecency_theme_apply](command-reference.md#frecency_theme_apply), [frecency_widget_get](command-reference.md#frecency_widget_get), [frecency_widget_manage](command-reference.md#frecency_widget_manage), [frecency_widget_move](command-reference.md#frecency_widget_move), [frecency_widget_resize](command-reference.md#frecency_widget_resize) |
| `apps.read.v2` | Read installed apps and intent catalogue | Everything apps.read permits, plus the read-only intent catalogue of exported activities, deep links and shortcuts with frecency_intent_catalogue. The catalogue is discovery data only; launching arbitrary exported activities is not granted. apps.read itself is unchanged. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_app_icon](command-reference.md#frecency_app_icon), [frecency_intent_catalogue](command-reference.md#frecency_intent_catalogue), [frecency_package_info](command-reference.md#frecency_package_info) |
| `events.read.v2` | Read the change feed | Read the durable change feed through named consumers: journal status, journal read, consumer read, ack, list and forget, restricted to journal-always metadata event types (configChanged, packageChanged, appLaunched, agentCardPosted, agentCardAction). Payloads carry revisions, counts, package names and card ids only, never config or card content. events.read is the legacy epoch and never receives the new feed types; holding both epochs reads the full journal. Consumers are actor-namespaced. | [frecency_event_consumer_ack](command-reference.md#frecency_event_consumer_ack), [frecency_event_consumer_forget](command-reference.md#frecency_event_consumer_forget), [frecency_event_consumer_read](command-reference.md#frecency_event_consumer_read), [frecency_event_consumers_list](command-reference.md#frecency_event_consumers_list), [frecency_event_journal_read](command-reference.md#frecency_event_journal_read), [frecency_event_journal_status](command-reference.md#frecency_event_journal_status) |
| `agentCards.post` | Post proactive agent cards | Post, list and manage your own structured home cards with frecency_agent_card_post, frecency_agent_cards_list and frecency_agent_card_manage. Cards are bounded plain-text data with allowlisted actions, subject to owner quiet-hours, priority, expiry and anti-spam policy. Other actors cards and the card policy are not included. | [frecency_agent_card_manage](command-reference.md#frecency_agent_card_manage), [frecency_agent_card_post](command-reference.md#frecency_agent_card_post), [frecency_agent_cards_list](command-reference.md#frecency_agent_cards_list) |
| `launcher.read.v3` | Read launcher structure, chrome and frecency config | Everything launcher.read.v2 permits, plus reading the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with frecency_frecency_get. Hidden-app existence is sensitive: launcher.read and launcher.read.v2 do not include it. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_widget_get](command-reference.md#frecency_widget_get) |
| `launcher.edit.v4` | Edit launcher structure, chrome, layout batches and frecency | Everything launcher.edit.v3 permits, plus reading and updating the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with frecency_frecency_get and frecency_frecency_update. launcher.edit, launcher.edit.v2 and launcher.edit.v3 are unchanged and do not include frecency access. | [frecency_add_widget](command-reference.md#frecency_add_widget), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_chrome_set](command-reference.md#frecency_chrome_set), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_frecency_update](command-reference.md#frecency_frecency_update), [frecency_grid_set](command-reference.md#frecency_grid_set), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_layout_apply](command-reference.md#frecency_layout_apply), [frecency_page_manage](command-reference.md#frecency_page_manage), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_provider_manage](command-reference.md#frecency_provider_manage), [frecency_select_page](command-reference.md#frecency_select_page), [frecency_theme_apply](command-reference.md#frecency_theme_apply), [frecency_widget_get](command-reference.md#frecency_widget_get), [frecency_widget_manage](command-reference.md#frecency_widget_manage), [frecency_widget_move](command-reference.md#frecency_widget_move), [frecency_widget_resize](command-reference.md#frecency_widget_resize) |
| `apps.read.v3` | Read installed apps, intent catalogue, frecency explain and usage analytics | Everything apps.read.v2 permits, plus per-app frecency score breakdowns with frecency_frecency_explain, aggregate usage analytics with frecency_usage_analytics, app catalogue sort=frecency, and catalogue/explain/analytics includeHidden. Usage-derived behaviour data and hidden-app existence are sensitive: apps.read and apps.read.v2 do not include them. Analytics are aggregates only; no raw usage events are returned. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_app_icon](command-reference.md#frecency_app_icon), [frecency_frecency_explain](command-reference.md#frecency_frecency_explain), [frecency_intent_catalogue](command-reference.md#frecency_intent_catalogue), [frecency_package_info](command-reference.md#frecency_package_info), [frecency_usage_analytics](command-reference.md#frecency_usage_analytics) |
| `launcher.read.v4` | Read launcher structure, chrome, frecency, gestures, search providers, profiles | Everything launcher.read.v3 permits, plus reading gesture mappings, the search provider registry (provider kinds, order, privacy classes and custom action titles; file roots and the web template are redacted for bundle holders) and layout profiles. Search query/execute are not included. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_gestures_get](command-reference.md#frecency_gestures_get), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_profiles_list](command-reference.md#frecency_profiles_list), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_search_providers_get](command-reference.md#frecency_search_providers_get), [frecency_widget_get](command-reference.md#frecency_widget_get) |
| `launcher.edit.v5` | Edit launcher structure, gestures, search providers, profiles | Everything launcher.edit.v4 permits, plus reading and updating gesture mappings, the search provider registry and layout profiles (including switching). This bundle does not reach DND or search execution: authoring a toggleDnd gesture additionally needs explicit command.dndSet, and writing custom search actions, file roots or the web template additionally needs explicit command.searchProvidersUpdate plus command.searchProviderExecute. DND set and search query/execute are not included. launcher.edit through launcher.edit.v4 are unchanged. | [frecency_add_widget](command-reference.md#frecency_add_widget), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_chrome_set](command-reference.md#frecency_chrome_set), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_frecency_update](command-reference.md#frecency_frecency_update), [frecency_gestures_get](command-reference.md#frecency_gestures_get), [frecency_gestures_update](command-reference.md#frecency_gestures_update), [frecency_grid_set](command-reference.md#frecency_grid_set), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_layout_apply](command-reference.md#frecency_layout_apply), [frecency_page_manage](command-reference.md#frecency_page_manage), [frecency_profile_switch](command-reference.md#frecency_profile_switch), [frecency_profiles_list](command-reference.md#frecency_profiles_list), [frecency_profiles_update](command-reference.md#frecency_profiles_update), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_provider_manage](command-reference.md#frecency_provider_manage), [frecency_search_providers_get](command-reference.md#frecency_search_providers_get), [frecency_search_providers_update](command-reference.md#frecency_search_providers_update), [frecency_select_page](command-reference.md#frecency_select_page), [frecency_theme_apply](command-reference.md#frecency_theme_apply), [frecency_widget_get](command-reference.md#frecency_widget_get), [frecency_widget_manage](command-reference.md#frecency_widget_manage), [frecency_widget_move](command-reference.md#frecency_widget_move), [frecency_widget_resize](command-reference.md#frecency_widget_resize) |
| `device.read.v2` | Read device measurements and Do Not Disturb state | Everything device.read permits, plus reading the Do Not Disturb interruption filter and whether notification-policy access is granted, with frecency_dnd_get. Setting DND is not included; it needs the explicit command.dndSet grant and owner-granted notification-policy access. | [frecency_device_state](command-reference.md#frecency_device_state), [frecency_dnd_get](command-reference.md#frecency_dnd_get) |
| `events.read.v3` | Read the change feed including profile changes | Everything events.read.v2 permits, plus profileChanged journal-always metadata (profile id, actor and reason only). events.read and events.read.v2 never receive the T4 types; holding legacy plus v2 plus v3 reads the full journal. | [frecency_event_consumer_ack](command-reference.md#frecency_event_consumer_ack), [frecency_event_consumer_forget](command-reference.md#frecency_event_consumer_forget), [frecency_event_consumer_read](command-reference.md#frecency_event_consumer_read), [frecency_event_consumers_list](command-reference.md#frecency_event_consumers_list), [frecency_event_journal_read](command-reference.md#frecency_event_journal_read), [frecency_event_journal_status](command-reference.md#frecency_event_journal_status) |
| `apps.read.v4` | Read installed apps, intent catalogue, frecency, roles and app shortcuts | Everything apps.read.v3 permits, plus role holder state with frecency_roles_list and the launcher shortcut catalogue with frecency_app_shortcuts (shortcut-host permission required; hidden apps excluded without hidden authority). Shortcut labels are app-supplied text. Launching or pinning shortcuts is not included. apps.read through apps.read.v3 are unchanged. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_app_icon](command-reference.md#frecency_app_icon), [frecency_app_shortcuts](command-reference.md#frecency_app_shortcuts), [frecency_frecency_explain](command-reference.md#frecency_frecency_explain), [frecency_intent_catalogue](command-reference.md#frecency_intent_catalogue), [frecency_package_info](command-reference.md#frecency_package_info), [frecency_roles_list](command-reference.md#frecency_roles_list), [frecency_usage_analytics](command-reference.md#frecency_usage_analytics) |
| `apps.launch.v2` | Open apps and launch app shortcuts | Everything apps.launch permits, plus launching one app shortcut with frecency_shortcut_launch (shortcut-host permission required, hidden authority re-checked). Pinning shortcuts and requesting roles are not included. apps.launch itself is unchanged. | [frecency_app_action](command-reference.md#frecency_app_action), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_app_icon](command-reference.md#frecency_app_icon), [frecency_launch_app](command-reference.md#frecency_launch_app), [frecency_package_info](command-reference.md#frecency_package_info), [frecency_shortcut_launch](command-reference.md#frecency_shortcut_launch) |
| `files.read.v2` | Read indexed file metadata | Read file-index status and search the metadata-only file index with frecency_search_query/frecency_search_read collection=files (name, path, size, modified time; never contents). Roots are owner-enrolled on the phone. Owner search collections, raw file reads and index rebuild are not included; files.read and search.read are unchanged and do not include the index. | [frecency_file_index_status](command-reference.md#frecency_file_index_status) |
| `lifecycle.read` | Read lifecycle health | Read listener/watchdog health with frecency_lifecycle_status. Listener heal and token lifecycle need explicit command grants. No existing bundle gains lifecycle access. | [frecency_lifecycle_status](command-reference.md#frecency_lifecycle_status) |
| `launcher.read.v5` | Read launcher structure and settings | Everything launcher.read.v4 permits, plus logging, limits, appearance (widgetDefault/background scopes) and control-ports reads. Appearance scope=themeFile is explicit-grant only and never bundle authority. launcher.read.v4 and earlier are unchanged. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_appearance_get](command-reference.md#frecency_appearance_get), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_control_ports_get](command-reference.md#frecency_control_ports_get), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_gestures_get](command-reference.md#frecency_gestures_get), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_limits_get](command-reference.md#frecency_limits_get), [frecency_logging_get](command-reference.md#frecency_logging_get), [frecency_profiles_list](command-reference.md#frecency_profiles_list), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_search_providers_get](command-reference.md#frecency_search_providers_get), [frecency_widget_get](command-reference.md#frecency_widget_get) |
| `launcher.edit.v6` | Edit launcher structure and settings | Everything launcher.edit.v5 permits, plus the launcher.read.v5 settings reads and logging/appearance (widgetDefault/background) writes with hard caps. Limits set, control-ports set, tsnet set and theme-file write are not included. launcher.edit.v5 and earlier are unchanged. | [frecency_add_widget](command-reference.md#frecency_add_widget), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_appearance_get](command-reference.md#frecency_appearance_get), [frecency_appearance_set](command-reference.md#frecency_appearance_set), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_chrome_set](command-reference.md#frecency_chrome_set), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_control_ports_get](command-reference.md#frecency_control_ports_get), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_frecency_update](command-reference.md#frecency_frecency_update), [frecency_gestures_get](command-reference.md#frecency_gestures_get), [frecency_gestures_update](command-reference.md#frecency_gestures_update), [frecency_grid_set](command-reference.md#frecency_grid_set), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_layout_apply](command-reference.md#frecency_layout_apply), [frecency_limits_get](command-reference.md#frecency_limits_get), [frecency_logging_get](command-reference.md#frecency_logging_get), [frecency_logging_set](command-reference.md#frecency_logging_set), [frecency_page_manage](command-reference.md#frecency_page_manage), [frecency_profile_switch](command-reference.md#frecency_profile_switch), [frecency_profiles_list](command-reference.md#frecency_profiles_list), [frecency_profiles_update](command-reference.md#frecency_profiles_update), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_provider_manage](command-reference.md#frecency_provider_manage), [frecency_search_providers_get](command-reference.md#frecency_search_providers_get), [frecency_search_providers_update](command-reference.md#frecency_search_providers_update), [frecency_select_page](command-reference.md#frecency_select_page), [frecency_theme_apply](command-reference.md#frecency_theme_apply), [frecency_widget_get](command-reference.md#frecency_widget_get), [frecency_widget_manage](command-reference.md#frecency_widget_manage), [frecency_widget_move](command-reference.md#frecency_widget_move), [frecency_widget_resize](command-reference.md#frecency_widget_resize) |
| `launcher.read.v6` | Read launcher structure, settings and app categories | Everything launcher.read.v5 permits, plus reading app categories and ungrouped apps with frecency_categories_list and membership suggestions with frecency_category_suggest. Editing categories is not included. launcher.read.v5 and earlier are unchanged. | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_appearance_get](command-reference.md#frecency_appearance_get), [frecency_categories_list](command-reference.md#frecency_categories_list), [frecency_category_suggest](command-reference.md#frecency_category_suggest), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_control_ports_get](command-reference.md#frecency_control_ports_get), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_gestures_get](command-reference.md#frecency_gestures_get), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_limits_get](command-reference.md#frecency_limits_get), [frecency_logging_get](command-reference.md#frecency_logging_get), [frecency_profiles_list](command-reference.md#frecency_profiles_list), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_search_providers_get](command-reference.md#frecency_search_providers_get), [frecency_widget_get](command-reference.md#frecency_widget_get) |
| `launcher.edit.v7` | Edit launcher structure, settings and app categories | Everything launcher.edit.v6 permits, plus reading app categories, membership suggestions, and creating, renaming, deleting and assigning apps to categories with frecency_category_manage. launcher.edit.v6 and earlier are unchanged. | [frecency_add_widget](command-reference.md#frecency_add_widget), [frecency_app_catalogue](command-reference.md#frecency_app_catalogue), [frecency_appearance_get](command-reference.md#frecency_appearance_get), [frecency_appearance_set](command-reference.md#frecency_appearance_set), [frecency_categories_list](command-reference.md#frecency_categories_list), [frecency_category_manage](command-reference.md#frecency_category_manage), [frecency_category_suggest](command-reference.md#frecency_category_suggest), [frecency_chrome_get](command-reference.md#frecency_chrome_get), [frecency_chrome_set](command-reference.md#frecency_chrome_set), [frecency_config_validate](command-reference.md#frecency_config_validate), [frecency_control_ports_get](command-reference.md#frecency_control_ports_get), [frecency_frecency_get](command-reference.md#frecency_frecency_get), [frecency_frecency_update](command-reference.md#frecency_frecency_update), [frecency_gestures_get](command-reference.md#frecency_gestures_get), [frecency_gestures_update](command-reference.md#frecency_gestures_update), [frecency_grid_set](command-reference.md#frecency_grid_set), [frecency_home_get](command-reference.md#frecency_home_get), [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue), [frecency_layout_apply](command-reference.md#frecency_layout_apply), [frecency_limits_get](command-reference.md#frecency_limits_get), [frecency_logging_get](command-reference.md#frecency_logging_get), [frecency_logging_set](command-reference.md#frecency_logging_set), [frecency_page_manage](command-reference.md#frecency_page_manage), [frecency_profile_switch](command-reference.md#frecency_profile_switch), [frecency_profiles_list](command-reference.md#frecency_profiles_list), [frecency_profiles_update](command-reference.md#frecency_profiles_update), [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue), [frecency_provider_manage](command-reference.md#frecency_provider_manage), [frecency_search_providers_get](command-reference.md#frecency_search_providers_get), [frecency_search_providers_update](command-reference.md#frecency_search_providers_update), [frecency_select_page](command-reference.md#frecency_select_page), [frecency_theme_apply](command-reference.md#frecency_theme_apply), [frecency_widget_get](command-reference.md#frecency_widget_get), [frecency_widget_manage](command-reference.md#frecency_widget_manage), [frecency_widget_move](command-reference.md#frecency_widget_move), [frecency_widget_resize](command-reference.md#frecency_widget_resize) |
| `diagnostics.read` | Read diagnostics | Redacted launcher log tail, crash logs, tsnet status (never the auth URL), listener status and the diagnostics bundle. Existing logs.read/lifecycle.read holders gain nothing. | [frecency_crash_logs](command-reference.md#frecency_crash_logs), [frecency_diagnostics_bundle](command-reference.md#frecency_diagnostics_bundle), [frecency_launcher_logs_tail](command-reference.md#frecency_launcher_logs_tail), [frecency_listener_status](command-reference.md#frecency_listener_status), [frecency_tsnet_status](command-reference.md#frecency_tsnet_status) |
| `launcher.safeMode` | Restart into safe mode | Restart Frecency into safe mode only (restart with safeMode true). Does not permit a plain restart, leaving safe mode, or any other operation; a plain restart needs the explicit command.restart grant. | [frecency_restart](command-reference.md#frecency_restart) |

## Operation index

| Ordinary command | MCP tool and parameters |
| --- | --- |
| [accessibilityAction](#accessibilityaction) | [frecency_accessibility_action](command-reference.md#frecency_accessibility_action) |
| [accessibilityGesture](#accessibilitygesture) | [frecency_accessibility_gesture](command-reference.md#frecency_accessibility_gesture) |
| [accessibilityGlobalAction](#accessibilityglobalaction) | [frecency_accessibility_global_action](command-reference.md#frecency_accessibility_global_action) |
| [accessibilitySnapshot](#accessibilitysnapshot) | [frecency_accessibility_snapshot](command-reference.md#frecency_accessibility_snapshot) |
| [activityCancel](#activitycancel) | [frecency_activity_cancel](command-reference.md#frecency_activity_cancel) |
| [activityConfigure](#activityconfigure) | [frecency_activity_configure](command-reference.md#frecency_activity_configure) |
| [activityRead](#activityread) | [frecency_activity_read](command-reference.md#frecency_activity_read) |
| [addWidget](#addwidget) | [frecency_add_widget](command-reference.md#frecency_add_widget) |
| [agentCardManage](#agentcardmanage) | [frecency_agent_card_manage](command-reference.md#frecency_agent_card_manage) |
| [agentCardPost](#agentcardpost) | [frecency_agent_card_post](command-reference.md#frecency_agent_card_post) |
| [agentCardsList](#agentcardslist) | [frecency_agent_cards_list](command-reference.md#frecency_agent_cards_list) |
| [agentCardsPolicy](#agentcardspolicy) | [frecency_agent_cards_policy](command-reference.md#frecency_agent_cards_policy) |
| [appAction](#appaction) | [frecency_app_action](command-reference.md#frecency_app_action) |
| [appArchive](#apparchive) | [frecency_app_archive](command-reference.md#frecency_app_archive) |
| [appCatalogue](#appcatalogue) | [frecency_app_catalogue](command-reference.md#frecency_app_catalogue) |
| [appIcon](#appicon) | [frecency_app_icon](command-reference.md#frecency_app_icon) |
| [appShortcuts](#appshortcuts) | [frecency_app_shortcuts](command-reference.md#frecency_app_shortcuts) |
| [appearanceGet](#appearanceget) | [frecency_appearance_get](command-reference.md#frecency_appearance_get) |
| [appearanceSet](#appearanceset) | [frecency_appearance_set](command-reference.md#frecency_appearance_set) |
| [automationDispatch](#automationdispatch) | [frecency_automation_dispatch](command-reference.md#frecency_automation_dispatch) |
| [automationHistory](#automationhistory) | [frecency_automation_history](command-reference.md#frecency_automation_history) |
| [automationHistoryEvent](#automationhistoryevent) | [frecency_automation_history_event](command-reference.md#frecency_automation_history_event) |
| [automationServiceSync](#automationservicesync) | [frecency_automation_service_sync](command-reference.md#frecency_automation_service_sync) |
| [automationStatus](#automationstatus) | [frecency_automation_status](command-reference.md#frecency_automation_status) |
| [backupCreate](#backupcreate) | [frecency_backup_create](command-reference.md#frecency_backup_create) |
| [backupPreview](#backuppreview) | [frecency_backup_preview](command-reference.md#frecency_backup_preview) |
| [backupRestore](#backuprestore) | [frecency_backup_restore](command-reference.md#frecency_backup_restore) |
| [backupsList](#backupslist) | [frecency_backups_list](command-reference.md#frecency_backups_list) |
| [batch](#batch) | [frecency_batch](command-reference.md#frecency_batch) |
| [bridgesGet](#bridgesget) | [frecency_bridges_get](command-reference.md#frecency_bridges_get) |
| [bridgesUpdate](#bridgesupdate) | [frecency_bridges_update](command-reference.md#frecency_bridges_update) |
| [capabilities](#capabilities) | [frecency_capabilities](command-reference.md#frecency_capabilities) |
| [categoriesList](#categorieslist) | [frecency_categories_list](command-reference.md#frecency_categories_list) |
| [categoryManage](#categorymanage) | [frecency_category_manage](command-reference.md#frecency_category_manage) |
| [categorySuggest](#categorysuggest) | [frecency_category_suggest](command-reference.md#frecency_category_suggest) |
| [chromeGet](#chromeget) | [frecency_chrome_get](command-reference.md#frecency_chrome_get) |
| [chromeSet](#chromeset) | [frecency_chrome_set](command-reference.md#frecency_chrome_set) |
| [configDiff](#configdiff) | [frecency_config_diff](command-reference.md#frecency_config_diff) |
| [configGet](#configget) | [frecency_config_get](command-reference.md#frecency_config_get) |
| [configReplace](#configreplace) | [frecency_config_replace](command-reference.md#frecency_config_replace) |
| [configSeed](#configseed) | [frecency_config_seed](command-reference.md#frecency_config_seed) |
| [configValidate](#configvalidate) | [frecency_config_validate](command-reference.md#frecency_config_validate) |
| [contentBatch](#contentbatch) | [frecency_content_batch](command-reference.md#frecency_content_batch) |
| [contentQuery](#contentquery) | [frecency_content_query](command-reference.md#frecency_content_query) |
| [contentWrite](#contentwrite) | [frecency_content_write](command-reference.md#frecency_content_write) |
| [controlPortsGet](#controlportsget) | [frecency_control_ports_get](command-reference.md#frecency_control_ports_get) |
| [controlPortsSet](#controlportsset) | [frecency_control_ports_set](command-reference.md#frecency_control_ports_set) |
| [controlStatus](#controlstatus) | [frecency_control_status](command-reference.md#frecency_control_status) |
| [crashLogs](#crashlogs) | [frecency_crash_logs](command-reference.md#frecency_crash_logs) |
| [dataProjection](#dataprojection) | [frecency_data_projection](command-reference.md#frecency_data_projection) |
| [dataSurfaceGet](#datasurfaceget) | [frecency_data_surface_get](command-reference.md#frecency_data_surface_get) |
| [dataSurfaceUpdate](#datasurfaceupdate) | [frecency_data_surface_update](command-reference.md#frecency_data_surface_update) |
| [deviceInfo](#deviceinfo) | [frecency_device_info](command-reference.md#frecency_device_info) |
| [deviceState](#devicestate) | [frecency_device_state](command-reference.md#frecency_device_state) |
| [diagnostics](#diagnostics) | [frecency_diagnostics](command-reference.md#frecency_diagnostics) |
| [diagnosticsBundle](#diagnosticsbundle) | [frecency_diagnostics_bundle](command-reference.md#frecency_diagnostics_bundle) |
| [displayScreenshot](#displayscreenshot) | [frecency_display_screenshot](command-reference.md#frecency_display_screenshot) |
| [dndGet](#dndget) | [frecency_dnd_get](command-reference.md#frecency_dnd_get) |
| [dndSet](#dndset) | [frecency_dnd_set](command-reference.md#frecency_dnd_set) |
| [eventConsumerAck](#eventconsumerack) | [frecency_event_consumer_ack](command-reference.md#frecency_event_consumer_ack) |
| [eventConsumerForget](#eventconsumerforget) | [frecency_event_consumer_forget](command-reference.md#frecency_event_consumer_forget) |
| [eventConsumerRead](#eventconsumerread) | [frecency_event_consumer_read](command-reference.md#frecency_event_consumer_read) |
| [eventConsumersList](#eventconsumerslist) | [frecency_event_consumers_list](command-reference.md#frecency_event_consumers_list) |
| [eventJournalConfigure](#eventjournalconfigure) | [frecency_event_journal_configure](command-reference.md#frecency_event_journal_configure) |
| [eventJournalRead](#eventjournalread) | [frecency_event_journal_read](command-reference.md#frecency_event_journal_read) |
| [eventJournalStatus](#eventjournalstatus) | [frecency_event_journal_status](command-reference.md#frecency_event_journal_status) |
| [fileIndexRebuild](#fileindexrebuild) | [frecency_file_index_rebuild](command-reference.md#frecency_file_index_rebuild) |
| [fileIndexStatus](#fileindexstatus) | [frecency_file_index_status](command-reference.md#frecency_file_index_status) |
| [fileList](#filelist) | [frecency_file_list](command-reference.md#frecency_file_list) |
| [fileManage](#filemanage) | [frecency_file_manage](command-reference.md#frecency_file_manage) |
| [fileMkdir](#filemkdir) | [frecency_file_mkdir](command-reference.md#frecency_file_mkdir) |
| [fileRead](#fileread) | [frecency_file_read](command-reference.md#frecency_file_read) |
| [fileWrite](#filewrite) | [frecency_file_write](command-reference.md#frecency_file_write) |
| [find](#find) | [frecency_find](command-reference.md#frecency_find) |
| [frecencyExplain](#frecencyexplain) | [frecency_frecency_explain](command-reference.md#frecency_frecency_explain) |
| [frecencyGet](#frecencyget) | [frecency_frecency_get](command-reference.md#frecency_frecency_get) |
| [frecencyUpdate](#frecencyupdate) | [frecency_frecency_update](command-reference.md#frecency_frecency_update) |
| [gesturesGet](#gesturesget) | [frecency_gestures_get](command-reference.md#frecency_gestures_get) |
| [gesturesUpdate](#gesturesupdate) | [frecency_gestures_update](command-reference.md#frecency_gestures_update) |
| [gridSet](#gridset) | [frecency_grid_set](command-reference.md#frecency_grid_set) |
| [homeGet](#homeget) | [frecency_home_get](command-reference.md#frecency_home_get) |
| [htmlWidgetRendererCrash](#htmlwidgetrenderercrash) | [frecency_html_widget_renderer_crash](command-reference.md#frecency_html_widget_renderer_crash) |
| [intent](#intent) | [frecency_intent](command-reference.md#frecency_intent) |
| [intentCatalogue](#intentcatalogue) | [frecency_intent_catalogue](command-reference.md#frecency_intent_catalogue) |
| [intentTyped](#intenttyped) | [frecency_intent_typed](command-reference.md#frecency_intent_typed) |
| [jobCancel](#jobcancel) | [frecency_job_cancel](command-reference.md#frecency_job_cancel) |
| [jobStart](#jobstart) | [frecency_job_start](command-reference.md#frecency_job_start) |
| [jobStatus](#jobstatus) | [frecency_job_status](command-reference.md#frecency_job_status) |
| [jobsList](#jobslist) | [frecency_jobs_list](command-reference.md#frecency_jobs_list) |
| [launchApp](#launchapp) | [frecency_launch_app](command-reference.md#frecency_launch_app) |
| [launcherCatalogue](#launchercatalogue) | [frecency_launcher_catalogue](command-reference.md#frecency_launcher_catalogue) |
| [launcherHandoff](#launcherhandoff) | [frecency_launcher_handoff](command-reference.md#frecency_launcher_handoff) |
| [launcherLogsTail](#launcherlogstail) | [frecency_launcher_logs_tail](command-reference.md#frecency_launcher_logs_tail) |
| [layoutApply](#layoutapply) | [frecency_layout_apply](command-reference.md#frecency_layout_apply) |
| [lifecycleStatus](#lifecyclestatus) | [frecency_lifecycle_status](command-reference.md#frecency_lifecycle_status) |
| [limitsGet](#limitsget) | [frecency_limits_get](command-reference.md#frecency_limits_get) |
| [limitsSet](#limitsset) | [frecency_limits_set](command-reference.md#frecency_limits_set) |
| [listenerHeal](#listenerheal) | [frecency_listener_heal](command-reference.md#frecency_listener_heal) |
| [listenerKeepaliveGet](#listenerkeepaliveget) | [frecency_listener_keepalive_get](command-reference.md#frecency_listener_keepalive_get) |
| [listenerKeepaliveSet](#listenerkeepaliveset) | [frecency_listener_keepalive_set](command-reference.md#frecency_listener_keepalive_set) |
| [listenerStatus](#listenerstatus) | [frecency_listener_status](command-reference.md#frecency_listener_status) |
| [loggingGet](#loggingget) | [frecency_logging_get](command-reference.md#frecency_logging_get) |
| [loggingSet](#loggingset) | [frecency_logging_set](command-reference.md#frecency_logging_set) |
| [longPress](#longpress) | [frecency_long_press](command-reference.md#frecency_long_press) |
| [museOpen](#museopen) | [frecency_muse_open](command-reference.md#frecency_muse_open) |
| [museStatus](#musestatus) | [frecency_muse_status](command-reference.md#frecency_muse_status) |
| [nativeDataStatus](#nativedatastatus) | [frecency_native_data_status](command-reference.md#frecency_native_data_status) |
| [notificationManage](#notificationmanage) | [frecency_notification_manage](command-reference.md#frecency_notification_manage) |
| [notificationsImportant](#notificationsimportant) | [frecency_notifications_important](command-reference.md#frecency_notifications_important) |
| [notificationsList](#notificationslist) | [frecency_notifications_list](command-reference.md#frecency_notifications_list) |
| [openAutomationSetup](#openautomationsetup) | [frecency_open_automation_setup](command-reference.md#frecency_open_automation_setup) |
| [ownShortcutsPublish](#ownshortcutspublish) | [frecency_own_shortcuts_publish](command-reference.md#frecency_own_shortcuts_publish) |
| [packageInfo](#packageinfo) | [frecency_package_info](command-reference.md#frecency_package_info) |
| [pageManage](#pagemanage) | [frecency_page_manage](command-reference.md#frecency_page_manage) |
| [policyConfirm](#policyconfirm) | [frecency_policy_confirm](command-reference.md#frecency_policy_confirm) |
| [policyGet](#policyget) | [frecency_policy_get](command-reference.md#frecency_policy_get) |
| [policySimulate](#policysimulate) | [frecency_policy_simulate](command-reference.md#frecency_policy_simulate) |
| [policyUpdate](#policyupdate) | [frecency_policy_update](command-reference.md#frecency_policy_update) |
| [policyValidate](#policyvalidate) | [frecency_policy_validate](command-reference.md#frecency_policy_validate) |
| [privilegedGet](#privilegedget) | [frecency_privileged_get](command-reference.md#frecency_privileged_get) |
| [privilegedUpdate](#privilegedupdate) | [frecency_privileged_update](command-reference.md#frecency_privileged_update) |
| [profileSwitch](#profileswitch) | [frecency_profile_switch](command-reference.md#frecency_profile_switch) |
| [profilesList](#profileslist) | [frecency_profiles_list](command-reference.md#frecency_profiles_list) |
| [profilesUpdate](#profilesupdate) | [frecency_profiles_update](command-reference.md#frecency_profiles_update) |
| [providerCatalogue](#providercatalogue) | [frecency_provider_catalogue](command-reference.md#frecency_provider_catalogue) |
| [providerManage](#providermanage) | [frecency_provider_manage](command-reference.md#frecency_provider_manage) |
| [remoteAccessInfo](#remoteaccessinfo) | [frecency_remote_access_info](command-reference.md#frecency_remote_access_info) |
| [remoteAuthDisable](#remoteauthdisable) | [frecency_remote_auth_disable](command-reference.md#frecency_remote_auth_disable) |
| [remoteAuthEnable](#remoteauthenable) | [frecency_remote_auth_enable](command-reference.md#frecency_remote_auth_enable) |
| [remoteAuthStatus](#remoteauthstatus) | [frecency_remote_auth_status](command-reference.md#frecency_remote_auth_status) |
| [remoteTokens](#remotetokens) | [frecency_remote_tokens](command-reference.md#frecency_remote_tokens) |
| [requestDeviceAccess](#requestdeviceaccess) | [frecency_request_device_access](command-reference.md#frecency_request_device_access) |
| [reset](#reset) | [frecency_config_reset](command-reference.md#frecency_config_reset) |
| [resourceControl](#resourcecontrol) | [frecency_resource_control](command-reference.md#frecency_resource_control) |
| [resourceUsage](#resourceusage) | [frecency_resource_usage](command-reference.md#frecency_resource_usage) |
| [restart](#restart) | [frecency_restart](command-reference.md#frecency_restart) |
| [roleRequest](#rolerequest) | [frecency_role_request](command-reference.md#frecency_role_request) |
| [rolesList](#roleslist) | [frecency_roles_list](command-reference.md#frecency_roles_list) |
| [screenshot](#screenshot) | [frecency_screenshot](command-reference.md#frecency_screenshot) |
| [scrollBy](#scrollby) | [frecency_scroll_by](command-reference.md#frecency_scroll_by) |
| [scrollTo](#scrollto) | [frecency_scroll_to](command-reference.md#frecency_scroll_to) |
| [searchCollections](#searchcollections) | [frecency_search_collections](command-reference.md#frecency_search_collections) |
| [searchIndex](#searchindex) | [frecency_search_index](command-reference.md#frecency_search_index) |
| [searchProviderExecute](#searchproviderexecute) | [frecency_search_provider_execute](command-reference.md#frecency_search_provider_execute) |
| [searchProvidersGet](#searchprovidersget) | [frecency_search_providers_get](command-reference.md#frecency_search_providers_get) |
| [searchProvidersQuery](#searchprovidersquery) | [frecency_search_providers_query](command-reference.md#frecency_search_providers_query) |
| [searchProvidersUpdate](#searchprovidersupdate) | [frecency_search_providers_update](command-reference.md#frecency_search_providers_update) |
| [searchQuery](#searchquery) | [frecency_search_query](command-reference.md#frecency_search_query) |
| [searchRead](#searchread) | [frecency_search_read](command-reference.md#frecency_search_read) |
| [selectPage](#selectpage) | [frecency_select_page](command-reference.md#frecency_select_page) |
| [sequence](#sequence) | [frecency_sequence](command-reference.md#frecency_sequence) |
| [setText](#settext) | [frecency_set_text](command-reference.md#frecency_set_text) |
| [shareInboxList](#shareinboxlist) | [frecency_share_inbox_list](command-reference.md#frecency_share_inbox_list) |
| [shareInboxManage](#shareinboxmanage) | [frecency_share_inbox_manage](command-reference.md#frecency_share_inbox_manage) |
| [shareSend](#sharesend) | [frecency_share_send](command-reference.md#frecency_share_send) |
| [shell](#shell) | [frecency_shell](command-reference.md#frecency_shell) |
| [shellSessionForget](#shellsessionforget) | [frecency_shell_session_forget](command-reference.md#frecency_shell_session_forget) |
| [shellSessionRead](#shellsessionread) | [frecency_shell_session_read](command-reference.md#frecency_shell_session_read) |
| [shellSessionStart](#shellsessionstart) | [frecency_shell_session_start](command-reference.md#frecency_shell_session_start) |
| [shellSessionStop](#shellsessionstop) | [frecency_shell_session_stop](command-reference.md#frecency_shell_session_stop) |
| [shellSessionsList](#shellsessionslist) | [frecency_shell_sessions_list](command-reference.md#frecency_shell_sessions_list) |
| [shellStream](#shellstream) | [frecency_shell_stream](command-reference.md#frecency_shell_stream) |
| [shellStreamStop](#shellstreamstop) | [frecency_shell_stream_stop](command-reference.md#frecency_shell_stream_stop) |
| [shortcutLaunch](#shortcutlaunch) | [frecency_shortcut_launch](command-reference.md#frecency_shortcut_launch) |
| [shortcutPin](#shortcutpin) | [frecency_shortcut_pin](command-reference.md#frecency_shortcut_pin) |
| [snapshot](#snapshot) | [frecency_snapshot](command-reference.md#frecency_snapshot) |
| [stateDiff](#statediff) | [frecency_state_diff](command-reference.md#frecency_state_diff) |
| [stateSnapshot](#statesnapshot) | [frecency_state_snapshot](command-reference.md#frecency_state_snapshot) |
| [tap](#tap) | [frecency_tap](command-reference.md#frecency_tap) |
| [taskerDelete](#taskerdelete) | [frecency_tasker_delete](command-reference.md#frecency_tasker_delete) |
| [taskerExport](#taskerexport) | [frecency_tasker_export](command-reference.md#frecency_tasker_export) |
| [taskerGet](#taskerget) | [frecency_tasker_get](command-reference.md#frecency_tasker_get) |
| [taskerImport](#taskerimport) | [frecency_tasker_import](command-reference.md#frecency_tasker_import) |
| [taskerList](#taskerlist) | [frecency_tasker_list](command-reference.md#frecency_tasker_list) |
| [taskerPersist](#taskerpersist) | [frecency_tasker_persist](command-reference.md#frecency_tasker_persist) |
| [taskerPut](#taskerput) | [frecency_tasker_put](command-reference.md#frecency_tasker_put) |
| [taskerRun](#taskerrun) | [frecency_tasker_run](command-reference.md#frecency_tasker_run) |
| [taskerStatus](#taskerstatus) | [frecency_tasker_status](command-reference.md#frecency_tasker_status) |
| [termuxRun](#termuxrun) | [frecency_termux_run](command-reference.md#frecency_termux_run) |
| [termuxStatus](#termuxstatus) | [frecency_termux_status](command-reference.md#frecency_termux_status) |
| [themeApply](#themeapply) | [frecency_theme_apply](command-reference.md#frecency_theme_apply) |
| [tokenLifecycle](#tokenlifecycle) | [frecency_token_lifecycle](command-reference.md#frecency_token_lifecycle) |
| [tsnetSet](#tsnetset) | [frecency_tsnet_set](command-reference.md#frecency_tsnet_set) |
| [tsnetStatus](#tsnetstatus) | [frecency_tsnet_status](command-reference.md#frecency_tsnet_status) |
| [uiDump](#uidump) | [frecency_ui_dump](command-reference.md#frecency_ui_dump) |
| [undoApply](#undoapply) | [frecency_undo_apply](command-reference.md#frecency_undo_apply) |
| [undoList](#undolist) | [frecency_undo_list](command-reference.md#frecency_undo_list) |
| [undoPreview](#undopreview) | [frecency_undo_preview](command-reference.md#frecency_undo_preview) |
| [usageAnalytics](#usageanalytics) | [frecency_usage_analytics](command-reference.md#frecency_usage_analytics) |
| [verifiedAction](#verifiedaction) | [frecency_verified_action](command-reference.md#frecency_verified_action) |
| [waitFor](#waitfor) | [frecency_wait_for](command-reference.md#frecency_wait_for) |
| [widgetGet](#widgetget) | [frecency_widget_get](command-reference.md#frecency_widget_get) |
| [widgetManage](#widgetmanage) | [frecency_widget_manage](command-reference.md#frecency_widget_manage) |
| [widgetMove](#widgetmove) | [frecency_widget_move](command-reference.md#frecency_widget_move) |
| [widgetResize](#widgetresize) | [frecency_widget_resize](command-reference.md#frecency_widget_resize) |

## accessibilityAction

Run one supported action on a node from an unexpired accessibility snapshot.

MCP: [`frecency_accessibility_action`](command-reference.md#frecency_accessibility_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.accessibilityAction` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.click` | action=click | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.longClick` | action=longClick | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.focus` | action=focus | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.clearFocus` | action=clearFocus | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.scrollForward` | action=scrollForward | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.scrollBackward` | action=scrollBackward | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.setText` | action=setText | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.select` | action=select | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.copy` | action=copy | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityAction.action.paste` | action=paste | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## accessibilityGesture

Perform one accessibility gesture (tap, hold, doubleTap, swipe, twoFingerSwipe) against an unexpired accessibility snapshot. Explicit per-gesture selector grant only; ui.control does not include gestures. Requires the owner to have enabled Frecency in Android Accessibility settings and the phone-only second gate in Privileged settings.

MCP: [`frecency_accessibility_gesture`](command-reference.md#frecency_accessibility_gesture). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.accessibilityGesture` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.tap` | gesture=tap | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.hold` | gesture=hold | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.doubleTap` | gesture=doubleTap | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.swipe` | gesture=swipe | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.twoFingerSwipe` | gesture=twoFingerSwipe | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## accessibilityGlobalAction

Perform one accessibility global action (back, home, recents, notifications, quickSettings, lockScreen, takeScreenshot). Explicit per-action selector grant only; lockScreen and takeScreenshot are never in any bundle, and ui.control does not include global actions. takeScreenshot triggers the system screenshot only; no image is returned. Requires Android accessibility enable plus the phone-only second gate.

MCP: [`frecency_accessibility_global_action`](command-reference.md#frecency_accessibility_global_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.accessibilityGlobalAction` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGlobalAction.action.back` | action=back | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGlobalAction.action.home` | action=home | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGlobalAction.action.recents` | action=recents | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGlobalAction.action.notifications` | action=notifications | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGlobalAction.action.quickSettings` | action=quickSettings | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGlobalAction.action.lockScreen` | action=lockScreen | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGlobalAction.action.takeScreenshot` | action=takeScreenshot | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## accessibilitySnapshot

Read a bounded snapshot of the active Android accessibility tree. The owner must first enable Frecency cross-app automation in Android Accessibility settings.

MCP: [`frecency_accessibility_snapshot`](command-reference.md#frecency_accessibility_snapshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.accessibilitySnapshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## activityCancel

Request best-effort thread interruption of one running activity. Does not roll back completed effects or prove Android stopped work. Poll activityRead. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`frecency_activity_cancel`](command-reference.md#frecency_activity_cancel). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.activityCancel` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## activityConfigure

Configure audit retention (retentionDays 1..90, maximumRecords 100..100000) and optionally rotate audit keys (new digest epoch; old chain keys retained for verification). Owner-only even for explicit-grant holders. Explicit command.activityConfigure grant only.

MCP: [`frecency_activity_configure`](command-reference.md#frecency_activity_configure). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.activityConfigure` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## activityRead

Read persistent command metadata without arguments or payloads, joined with audit fields (argumentsDigest, digestEpoch, authorizedBy, parentActivityId, seq/prevHash/rowHash, auditKind) when available. Filters: actor, outcome, command, since/until epoch milliseconds, mutatingOnly. Denied attempts coalesce per minute window into chained summaries plus live aggregates flagged unfinalised. Every response carries the audit chain head and prune checkpoint; verifyChain=true verifies the returned page plus checkpoint continuity. Retention is configurable with activityConfigure (default 7 days / 10000 records). Requires the matching explicit operation grant for scoped remote clients.

MCP: [`frecency_activity_read`](command-reference.md#frecency_activity_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.activityRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## addWidget

Place one new item in the first fitting free cells of pageId, or the selected page when omitted. For appGroup, pass components from frecency_app_catalogue and an optional title. The categories widget was removed: use the app drawer grouped browsing and frecency_categories_list / frecency_category_manage. For html, packageId optionally instantiates a widget-library template from frecency_launcher_catalogue (source, height mode and default span come from the template; title overrides its title). Returns the saved address and cell. Rejects locked or full pages without writing.

MCP: [`frecency_add_widget`](command-reference.md#frecency_add_widget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.addWidget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.addWidget.widgetType.html` | widgetType=html | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.addWidget.widgetType.appGroup` | widgetType=appGroup | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.addWidget.widgetType.suggestions` | widgetType=suggestions | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardManage

Dismiss or snooze one of your own agent cards. Acting on a card (approve/decline) is the owner tap only and cannot be done through this tool.

MCP: [`frecency_agent_card_manage`](command-reference.md#frecency_agent_card_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardManage.action.dismiss` | action=dismiss | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardManage.action.snooze` | action=snooze | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardPost

Post a structured proactive agent card to the home surface: kind briefing/alert/approval/status, priority low/normal/high/urgent, plain-text title/body, mandatory expiry, optional dedupeKey (re-posting updates your card; kind/actions and, for approvals, title/body cannot change on update), and at most 4 allowlisted actions (approve, decline, dismiss, snooze, openPage, launchApp, openUrl https, openMuse with museOpen authority). Cards are data, never HTML or arbitrary intents. Approval cards require approve+decline and only record the owner decision on the change feed; card actions require a real owner touch and cannot be tapped by automation. Subject to owner quiet hours, scoped priority cap and per-actor anti-spam rate limits. Explicit command.agentCardPost grant or agentCards.post.

MCP: [`frecency_agent_card_post`](command-reference.md#frecency_agent_card_post). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardPost` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardsList

List agent cards visible to this actor (scoped actors see only their own; owner sees all), priority-ordered, with state, expiry, visibility under quiet hours and resolution. includeResolved reports recently resolved cards.

MCP: [`frecency_agent_cards_list`](command-reference.md#frecency_agent_cards_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardsPolicy

Get or set the owner agent-card posting policy: quiet hours (device-local minutes), urgent during quiet hours, maximum active cards, per-actor hourly/daily post caps and the maximum priority scoped actors may post. A corrupt policy fails closed and is reported as policyCorrupt; set repairs it. Set is owner-only in the handler whatever grant is presented; policy is private state outside configuration, backup and sync.

MCP: [`frecency_agent_cards_policy`](command-reference.md#frecency_agent_cards_policy). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardsPolicy` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardsPolicy.action.get` | action=get | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardsPolicy.action.set` | action=set | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appAction

Run one app action on a launchable component: launch, addShortcut, appInfo, uninstall, or forceStop. Force stop prefers the Shizuku shell bridge when ready, else root, and reports root_unavailable when neither is available. Uninstall asks Android to show its confirmation dialog; outcome uninstall_confirmation_requested means dispatched, not removed — removal is observed and logged separately.

MCP: [`frecency_app_action`](command-reference.md#frecency_app_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appAction` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.launch` | action=launch | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.addShortcut` | action=addShortcut | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.appInfo` | action=appInfo | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.uninstall` | action=uninstall | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.forceStop` | action=forceStop | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appArchive

Launcher-level app archive (freeze) beyond the hide list, and unused-app detection. action=list: archived apps with archivedAt and Android-archive state. action=archive/unarchive: move one package in/out of the archive; archived apps leave every Frecency surface (drawer/search/dock/groups/catalogue/snapshot/notifications/shortcuts) and frecency ranking. This is NOT an Android freeze: without root/device-owner Frecency cannot stop or disable another app, and the app stays launchable outside Frecency. requestAndroidArchive=true additionally asks Android's archive API (API 35+, installer-of-record only); the result reports requested/failed, never verified. action=unused: surfacing only, candidates not used in unusedDays (default 60) with reasons; nothing is archived automatically, and without usage access only install age is used and reported. Hidden/archived packages are excluded for actors without hidden authority. Explicit command.appArchive grant only; archive/unarchive need the launcher.frecency cell.

MCP: [`frecency_app_archive`](command-reference.md#frecency_app_archive). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appArchive` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appArchive.action.list` | action=list | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appArchive.action.archive` | action=archive | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appArchive.action.unarchive` | action=unarchive | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appArchive.action.unused` | action=unused | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appCatalogue

List the launcher app catalogue with stable semantic IDs, human labels, package names, and components, plus the supported app actions. Optional query filters on label and package name; with usage authority, query matches rank by text-match quality then frecency. offset/limit page the result (follow nextOffset while hasMore); entryCount is the full match count. sort is label (default), foreground (descending foregroundMilliseconds over windowDays, default 7; falls back to label order with null values when usage access is missing) or frecency (pins first in config order, then model score with frecencyScore per entry, excluded packages removed; needs explicit command.appCatalogue.sort.frecency, command.appCatalogue, or apps.read.v3; non-owner scores are rounded to two decimals). Hidden apps are excluded unless includeHidden is true, which needs frecency/hidden authority (apps.read.v3, launcher.read.v3, launcher.edit.v4, command.frecencyGet, command.appCatalogue or command.configGet); entries then carry hidden flags. Hide is presentation, not access control.

MCP: [`frecency_app_catalogue`](command-reference.md#frecency_app_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appCatalogue.sort.label` | sort=label | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appCatalogue.sort.foreground` | sort=foreground | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appCatalogue.sort.frecency` | sort=frecency | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appIcon

Read launchable activity icons as bounded encoded images. Use component for one icon or components (up to 32) for a batch in one round trip; results keyed by component under icons. sizePixels defaults to 64, accepts 16 through 128, and buckets to 64/96/128. format png (default) or webp (smaller). Works through the shared HTML and network command API.

MCP: [`frecency_app_icon`](command-reference.md#frecency_app_icon). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appIcon` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appShortcuts

Launcher shortcut catalogue via LauncherApps. Requires Frecency to be the default launcher (shortcut-host permission); when not held the blocker is reported and no partial data returns. Hidden apps are excluded without hidden authority. Labels are app-supplied text, bounded, never markup. Explicit command.appShortcuts grant or apps.read.v4.

MCP: [`frecency_app_shortcuts`](command-reference.md#frecency_app_shortcuts). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appShortcuts` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appearanceGet

Read appearance by scope: widgetDefault (default widget style), background (launcher background), mode (light/dark/system, reduceMotion, haptics, iconSize small|standard|large, iconShape system|circle|roundedSquare|square, themedIcons, labelLines 1|2), drawer (layout grid|list, openKeyboard, showSuggestions, searchHidden, and organization with browseMode, categoryPresentation, sectionCollapseMode, withinCategorySort, categoryOrder, gestureFilterMode as enum values only; null in document means never chosen and effective shows what applies), themeFile (one theme document by themeId; explicit command.appearanceGet grant only, never bundle authority). launcher.read.v5 for the non-themeFile scopes.

MCP: [`frecency_appearance_get`](command-reference.md#frecency_appearance_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appearanceGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceGet.scope.widgetDefault` | scope=widgetDefault | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceGet.scope.background` | scope=background | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceGet.scope.themeFile` | scope=themeFile | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appearanceSet

Write appearance by scope: widgetDefault, background, mode or drawer (launcher.edit.v6). document is the style/background object ({color #RRGGBB, wallpaper file name, fit crop|fit|stretch, dim 0-80} for scope=background; fit and dim act on the wallpaper file), or {mode light|dark|system, reduceMotion, haptics, iconSize, iconShape, themedIcons, labelLines} for scope=mode, or {layout grid|list, openKeyboard, showSuggestions, searchHidden, organization} for scope=drawer. organization takes only browseMode, categoryPresentation, sectionCollapseMode, withinCategorySort, categoryOrder and gestureFilterMode (values as appearanceGet returns them): a missing key is unchanged, null means never chosen, any other key or value refuses the whole request, and it files no app. clear=true resets the scope to factory defaults; it leaves organization values and cannot be combined with organization. scope=themeFile is refused: theme-file write has no undo pre-image this tranche. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`frecency_appearance_set`](command-reference.md#frecency_appearance_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appearanceSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceSet.scope.widgetDefault` | scope=widgetDefault | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceSet.scope.background` | scope=background | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceSet.scope.themeFile` | scope=themeFile | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationDispatch

Run the typed action array used by HTML widgets. Action fields: frecency://docs/guides/actions-state; Accessibility actions and humanized gestures: frecency://docs/guides/actions-ui.

MCP: [`frecency_automation_dispatch`](command-reference.md#frecency_automation_dispatch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationDispatch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationHistory

Browse persistent causal automation metadata with seven-day/20000-record retention. Exact optional kind/name/outcome/traceId/recordId filters; newest first, limit/offset pagination. Links event to handler and command via traceId and parentId. No request arguments or payloads. Payload retention is separate. History starts at installation; it is not an audit of every Android action. Script simulation was removed with the script runtime in 0.97.0.

MCP: [`frecency_automation_history`](command-reference.md#frecency_automation_history). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationHistory` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationHistoryEvent

Read a retained event payload by automationHistory event recordId. This grant discloses all event sources; current Android source permissions are rechecked. Expired, omitted or restarted journal payloads fail explicitly.

MCP: [`frecency_automation_history_event`](command-reference.md#frecency_automation_history_event). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationHistoryEvent` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationServiceSync

Ask the private Android service to reload its public configuration and re-register widget event subscriptions.

MCP: [`frecency_automation_service_sync`](command-reference.md#frecency_automation_service_sync). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationServiceSync` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationStatus

Read automation event types, widget subscription fields, Android access state and inactive widget units.

MCP: [`frecency_automation_status`](command-reference.md#frecency_automation_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupCreate

Create an AES-GCM encrypted portable home and widget-state snapshot. Passphrase required. Remote credentials and control ports always remain outside backups. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`frecency_backup_create`](command-reference.md#frecency_backup_create). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupCreate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupPreview

Decrypt and validate an archive into protected staging without replacing current state. Returns counts, previewId and sha256 for explicit restore confirmation. A legacy categories widget in the archive is counted in migratedCategoriesWidgets and will be migrated on restore; preview writes no migration archive and does not touch the live home. Preview expires after 15 minutes. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`frecency_backup_preview`](command-reference.md#frecency_backup_preview). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupPreview` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupRestore

Replace home from a validated preview, with rollback recovery and an undo-journal entry for the previous configuration document (partial scope: assets and custom-app runtime are not in the undo pre-image; owner allowWithoutUndo proceeds when the pre-image exceeds the journal cap). A legacy chat section in an older archive is ignored. Requires previewId, exact sha256 and confirm=true. Restored widgets remain inactive unless activateAutomation=true. Imported pending or claimed app timers always require review; active alerts and native sessions are not resumed. Remote auth and ports remain. A legacy categories widget in the archive is dropped and archived to private storage before applying, launcher.categories is preserved, grouped drawer browsing is enabled when an enabled widget migrated and no browse mode was chosen, and the count is reported as migratedCategoriesWidgets.

MCP: [`frecency_backup_restore`](command-reference.md#frecency_backup_restore). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupRestore` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupsList

List encrypted archive paths and metadata without reading contents. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`frecency_backups_list`](command-reference.md#frecency_backups_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## batch

Execute 1 to 16 read-only calls in parallel on the phone in one round trip. Each call is {type, request?, id?}: type is a frecency_*/dikciz_* tool name or ordinary command type, request its arguments (inner _ack/_fields are stripped and applied per call; autoRequestPermissions is rejected), id an optional unique 1..64 character label echoed in results. Only selector-cell read-only operations are allowed; wrappers, jobs, shell, remote-auth/token administration, screenshots, diagnosticsBundle, policySimulate, long-poll eventJournalRead and file hash=true are rejected, and any invalid or ungranted call denies the whole batch before anything executes. Every call is grant/policy pre-checked under your actor, then dispatched through the full pipeline with its own execution identity and result filtering. timeoutMs bounds the whole batch (1000..30000, default 15000). Results are per-call {index, type, id?, ok, result|error, elapsedMilliseconds} in call order; the response is capped at 2 MiB with explicit per-call truncation markers. Needs explicit command.batch plus each inner command grant; no bundle includes it.

MCP: [`frecency_batch`](command-reference.md#frecency_batch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.batch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bridgesGet

Read bridge enablement, allowlists, destinations and dormant-holder suspension. Owner-only and non-delegable: explicit command.bridgesGet grants are inert. Tasker is a general bridge: its section is the gate plus last-run outcome and any pre-0.98 migration notice (previously allowlisted task names; inbound removed). Works in safe mode.

MCP: [`frecency_bridges_get`](command-reference.md#frecency_bridges_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bridgesGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bridgesUpdate

Update bridge allowlists/destinations (owner only, sensitive admin). Enabling or disabling a bridge, dormant-holder reaffirmation and corrupt-state reset are phone-only enrolment acts and are refused for owner tokens and jobs. patch fields: termux{enabled,allowedRoots}, tasker{enabled,writeEnabled,writePrefix} (writeEnabled/writePrefix are phone-only like enablement), muse{enabled,deepLinkTemplate}, share{enabled,destinations,autoForwardTextDestinationId}, reaffirmHolders (bridge:holder ids), reset. Optional expectedRevision CAS from bridgesGet. Enabling bumps the dormant-grant epoch: pre-existing scoped holders are suspended until reaffirmed on the phone.

MCP: [`frecency_bridges_update`](command-reference.md#frecency_bridges_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bridgesUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## capabilities

Discover what this build can do, what is blocked and by what, and what the caller may use: build identity, caller grants, feature registry with state/blockedBy/tools, and (owner only) transports, device access, bridges, limits and audit chain head. Scoped callers receive a fail-closed allowlisted view: only their own caller block, features whose tools they can call, and blockers for those features. Explicit command.capabilities grant only; not a base tool.

MCP: [`frecency_capabilities`](command-reference.md#frecency_capabilities). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.capabilities` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## categoriesList

List app categories (first-class named membership lists, independent of placed widgets): id, title, member components and counts, whether categories are materialized (absent namespace means implicit categories derived from enabled app-group widgets, id = group widget id; the first categoryManage write materializes them), plus ungrouped launchable apps (label, component, packageName; hidden apps excluded without hidden authority) up to limit. An app may belong to several categories. The app drawer grouped browsing and the Frequent widget category sections render from this list. Needs explicit command.categoriesList, launcher.read.v6 or launcher.edit.v7.

MCP: [`frecency_categories_list`](command-reference.md#frecency_categories_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.categoriesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## categoryManage

Create, rename, delete and assign apps to categories. action create: title, optional categoryId (slug derived from title when omitted) and optional initial components. rename: categoryId and title. delete: categoryId and confirm true; members become ungrouped, placed app-group tiles are untouched. assign/unassign: categoryId plus component or components (idempotent; an app may be in several categories). Membership is per package. The first write materializes implicit app-group-derived categories. Optional expectedConfigRevision CAS. Journaled for undo. Returns the full category list with ungrouped apps. Blocked in safe mode. Needs explicit command.categoryManage or launcher.edit.v7.

MCP: [`frecency_category_manage`](command-reference.md#frecency_category_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.categoryManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.categoryManage.action.create` | action=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.categoryManage.action.rename` | action=rename | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.categoryManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.categoryManage.action.assign` | action=assign | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.categoryManage.action.unassign` | action=unassign | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## categorySuggest

Suggest a category for each ungrouped launchable app (hidden, archived and don't-learn apps excluded without hidden authority) with an on-device classifier: a bundled popular-app table, Android manifest roles and categories, a bundled known-apps table of labelled packages the popular table lacks, a bundled embedding student over label and package (suggest-only, below the encryption-name rule), a bundled keyword model over package, label, description and owner notes and tags, same-developer and app-graph links (the graph only while graph search or graph surfaces are on), and similarity to existing categories. No network. New category names follow the chosen taxonomy axis (purpose when none is chosen); with axis none only existing categories are suggested. Each suggestion carries component, label, packageName, categoryId/categoryTitle when an existing category fits, suggestedNewCategory when only a new category fits, score, confidence (high/medium/low/none), evidenceTier (EXACT_POPULAR_APP, MANIFEST_AND_MODEL, EXPLICIT_MANIFEST_ROLE, KNOWN_APP, NAME_EMBEDDING, MODEL_FEATURE_HIT, DEVELOPER_OR_GRAPH_LINK, MEMBER_CENTROID or NONE) and reasons. score and confidence are ordinal encodings of evidenceTier only (100/85/80/75/70/60/45/40/0 and high/medium/low/none): not probabilities, not calibrated, and their gaps carry no meaning; judge a suggestion by its tier and reasons. Suggest-only: nothing is applied without frecency_category_manage. Pinned, dismissed or hand-removed memberships are suppressed. Suggestions are advisory: apply them with frecency_category_manage assign (creating the category first when suggestedNewCategory is set). Needs explicit command.categorySuggest, launcher.read.v6 or launcher.edit.v7.

MCP: [`frecency_category_suggest`](command-reference.md#frecency_category_suggest). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.categorySuggest` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## chromeGet

Read the native chrome configuration: dockMode (static, recents, frecency or predictive), dockCount, dockHeightDp, dockShowLabels, rememberLastPage, groupAutoSort, pageIndicatorMode (auto, compact, overlay, autoHide or hidden), the ordered chromeShortcuts mini-shortcut row, and usageAccessAvailable for the recents/frecency/predictive dock. Returns configuration only, never the dock app list or usage data.

MCP: [`frecency_chrome_get`](command-reference.md#frecency_chrome_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.chromeGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## chromeSet

Partially update the native chrome configuration; at least one field is required and omitted fields keep their values. dockMode static hides the native dock row (page dock widgets only), recents shows most recently foregrounded apps, frecency ranks by frequency plus recency, predictive puts next-app suggestions first and fills remaining slots from the frecency ranking (computed even with no suggestions widget placed; hidden/excluded/dont-learn never appear); the dynamic modes need Android usage access for their ranking and exclude Frecency itself. dockCount is 1 to 16 (the row scrolls horizontally past the screen width). dockHeightDp is the dock row height, 48 to 96, default 64; icons match the frequent-apps grid (48dp at the default height) with no pill background. dockShowLabels shows text labels under bottom chrome shortcut icons only (default false; toggle tiles always label; the frequent/recents dock row never labels). rememberLastPage (default true) returns Home to the last selected page instead of the home page, across app launches and process death. groupAutoSort (default true) is the global default for in-group member order: pins first, then frecency plus next-app prediction, hysteresis-stable; a group widget autoSort field overrides it per group. pageIndicatorMode auto is the full rail, compact shrinks it in layout, overlay floats it over the page, autoHide (default) floats it over the page taking no layout space and fades it after page changes, hidden removes it. Both axes use the same mode; a rail appears only when its axis has at least two pages. chromeShortcuts replaces the whole bottom mini-shortcut row (0 to 8 entries; empty hides the row unless page indicators are also hidden, in which case one launcher-control pill stays as a touch path to settings): each entry is {kind:app, component, label?} with a component from frecency_app_catalogue, {kind:action, action:appDrawer|pageSearch|assistant|launcherControl, label?}, {kind:toggle, toggle:mcp|tsnet|accessibilityGate|notificationGate|doNotDisturb|flashlight|safeMode|shizuku|termux|tasker|connectivityCheck, label?} quick-toggle tile with live state, or {kind:page, pageId, label?}. Saved under launcher.chrome; builds before 0.40.0 preserve but ignore it. Blocked in safe mode.

MCP: [`frecency_chrome_set`](command-reference.md#frecency_chrome_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.chromeSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configDiff

Diff configuration documents by stable ID (pages/widgets matched by ID, so moves read as moves). from defaults to current; fromRevision resolves a retained undo pre-image; to defaults to current. fromRevision resolves only pre-images visible to the caller (own entries, or any for the owner); another actor's pre-image reads as not-found. An invalid to document returns valid=false with the validation error instead of throwing. HTML sources diff as hash+line counts unless includeSource and the caller is owner or holds configGet. Explicit command.configDiff grant only; never part of launcher.read.

MCP: [`frecency_config_diff`](command-reference.md#frecency_config_diff). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configDiff` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configGet

Read the clean validated Frecency configuration document with its structural configRevision and configFullRevision. Broken saved items are set aside (quarantined), never in the document: the result carries quarantineDigest (empty when clean) and quarantined[{kind,id,pageId?,path,errorCode,headline}] with no raw content or technical detail.

MCP: [`frecency_config_get`](command-reference.md#frecency_config_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configReplace

Validate, journal, atomically save, and reload a complete Frecency configuration document. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision is a CAS guard against concurrent edits; allowWithoutUndo (owner only) proceeds when the undo pre-image exceeds the journal cap. Over a quarantined disk this discards broken items: owner + discardQuarantined=true required, raw archived first. A legacy categories widget in the document is dropped and archived to private storage, launcher.categories is preserved, grouped drawer browsing is enabled when an enabled widget migrated and no browse mode was chosen, and the count is reported as migratedCategoriesWidgets.

MCP: [`frecency_config_replace`](command-reference.md#frecency_config_replace). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configReplace` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configSeed

Validate, journal, atomically save, and reload a complete Frecency configuration document before launcher use. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace. Over a quarantined disk this discards broken items: owner + discardQuarantined=true required, raw archived first. A legacy categories widget in the document is dropped and archived to private storage, launcher.categories is preserved, grouped drawer browsing is enabled when an enabled widget migrated and no browse mode was chosen, and the count is reported as migratedCategoriesWidgets.

MCP: [`frecency_config_seed`](command-reference.md#frecency_config_seed). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configSeed` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configValidate

Dry-run the strict configuration parse and validation used by configReplace, without saving, rendering or activating anything. Returns valid with page/widget counts, or a configuration_invalid error. Works in safe mode and while storage access blocks the saved configuration.

MCP: [`frecency_config_validate`](command-reference.md#frecency_config_validate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configValidate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## contentBatch

Apply at most 32 validated writes atomically within one Android provider. Earlier create results may supply allowlisted foreign-key back references. No arbitrary URI or SQL.

MCP: [`frecency_content_batch`](command-reference.md#frecency_content_batch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.contentBatch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.rawContacts` | resource=rawContacts | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.contactData` | resource=contactData | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarEvents` | resource=calendarEvents | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarReminders` | resource=calendarReminders | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.operation.create` | operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.operation.update` | operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.operation.delete` | operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.rawContacts.operation.create` | resource=rawContacts, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.rawContacts.operation.update` | resource=rawContacts, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.rawContacts.operation.delete` | resource=rawContacts, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.contactData.operation.create` | resource=contactData, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.contactData.operation.update` | resource=contactData, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.contactData.operation.delete` | resource=contactData, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarEvents.operation.create` | resource=calendarEvents, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarEvents.operation.update` | resource=calendarEvents, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarEvents.operation.delete` | resource=calendarEvents, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarReminders.operation.create` | resource=calendarReminders, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarReminders.operation.update` | resource=calendarReminders, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentBatch.resource.calendarReminders.operation.delete` | resource=calendarReminders, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## contentQuery

Read one bounded page from an allowlisted Android provider. Filter values use bound arguments. Query is literal substring search. Follow hasMore using offset plus returned item count.

MCP: [`frecency_content_query`](command-reference.md#frecency_content_query). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.contentQuery` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.contacts` | resource=contacts | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.phones` | resource=phones | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.emails` | resource=emails | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.rawContacts` | resource=rawContacts | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.contactData` | resource=contactData | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.calendars` | resource=calendars | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.calendarEvents` | resource=calendarEvents | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.calendarInstances` | resource=calendarInstances | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.calendarReminders` | resource=calendarReminders | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## contentWrite

Create, update or delete a single Android provider row. Native data status lists writable resources and columns. Android permissions and provider rules apply.

MCP: [`frecency_content_write`](command-reference.md#frecency_content_write). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.contentWrite` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.rawContacts` | resource=rawContacts | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.contactData` | resource=contactData | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarEvents` | resource=calendarEvents | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarReminders` | resource=calendarReminders | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.operation.create` | operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.operation.update` | operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.operation.delete` | operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.rawContacts.operation.create` | resource=rawContacts, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.rawContacts.operation.update` | resource=rawContacts, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.rawContacts.operation.delete` | resource=rawContacts, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.contactData.operation.create` | resource=contactData, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.contactData.operation.update` | resource=contactData, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.contactData.operation.delete` | resource=contactData, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarEvents.operation.create` | resource=calendarEvents, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarEvents.operation.update` | resource=calendarEvents, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarEvents.operation.delete` | resource=calendarEvents, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarReminders.operation.create` | resource=calendarReminders, operation=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarReminders.operation.update` | resource=calendarReminders, operation=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentWrite.resource.calendarReminders.operation.delete` | resource=calendarReminders, operation=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## controlPortsGet

Read configured control listener ports, listen address, keepalive and record validity. Non-sensitive: launcher.read.v5. Never returns a file path. Works in safe mode.

MCP: [`frecency_control_ports_get`](command-reference.md#frecency_control_ports_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.controlPortsGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## controlPortsSet

Set control listener ports (1024..65535, distinct). Sensitive and owner-only. There is deliberately no listen-address field: the address is phone-only and is preserved, as is keepalive. Listeners restart and existing connections close; reconnect on the new ports.

MCP: [`frecency_control_ports_set`](command-reference.md#frecency_control_ports_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.controlPortsSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## controlStatus

Read the complete local command contract, limits, transports, and safe-mode state.

MCP: [`frecency_control_status`](command-reference.md#frecency_control_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.controlStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## crashLogs

List crash logs, or read one by name (crash-<epochMillis>-<pid>.log) with head-kept redacted text. No path argument is accepted. diagnostics.read.

MCP: [`frecency_crash_logs`](command-reference.md#frecency_crash_logs). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.crashLogs` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dataProjection

Read one narrow data projection: agenda (calendar instances in the next hours, title/begin/end/allDay/location only), contacts (display name, starred, hasPhone only; never numbers or emails), frecency (whole launchable pool ranked by frecency: label, component, package, app category or null, predictive-dock flag; hidden apps excluded, no counts or scores), notifications (the policy-filtered important projection, no action tokens), device (battery/charging/storage/network), clock (time, timezone, next alarm), muse (bridge/app state, pending Muse notification count or null when unknown, Frecency approvals pending; counts and booleans only, never notification content) or weather (current/today/hourly/daily for a manually chosen city via Open-Meteo; no location permission, city and units are request parameters). Agenda/contacts need the Android read permission plus phone enrolment and degrade to state=unavailable with a reason. Placed widgets need a per-widget consent for this exact kind and source; other actors need the explicit command.dataProjection.kind.<kind> grant. No bundle includes projections.

MCP: [`frecency_data_projection`](command-reference.md#frecency_data_projection). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dataProjection` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.agenda` | kind=agenda | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.contacts` | kind=contacts | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.frecency` | kind=frecency | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.notifications` | kind=notifications | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.device` | kind=device | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.clock` | kind=clock | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.weather` | kind=weather | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.muse` | kind=muse | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.units.fahrenheit` | units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.units.celsius` | units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.agenda.units.fahrenheit` | kind=agenda, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.agenda.units.celsius` | kind=agenda, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.contacts.units.fahrenheit` | kind=contacts, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.contacts.units.celsius` | kind=contacts, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.frecency.units.fahrenheit` | kind=frecency, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.frecency.units.celsius` | kind=frecency, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.notifications.units.fahrenheit` | kind=notifications, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.notifications.units.celsius` | kind=notifications, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.device.units.fahrenheit` | kind=device, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.device.units.celsius` | kind=device, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.clock.units.fahrenheit` | kind=clock, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.clock.units.celsius` | kind=clock, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.weather.units.fahrenheit` | kind=weather, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.weather.units.celsius` | kind=weather, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.muse.units.fahrenheit` | kind=muse, units=fahrenheit | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.muse.units.celsius` | kind=muse, units=celsius | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dataSurfaceGet

Read data-surface state: per-domain content enrolments (calendar/contacts, read and write, with Android permission declared/granted state), per-widget projection consents, file-index configuration and index summary. Owner-only and non-delegable: explicit command.dataSurfaceGet grants are inert. Works in safe mode.

MCP: [`frecency_data_surface_get`](command-reference.md#frecency_data_surface_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dataSurfaceGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dataSurfaceUpdate

Update data-surface state. Owner-only. Enrolments, widget consents, file-index enablement/roots and reset are phone-only (owner UI) and refused for owner tokens; file-index maximumFiles/extensions may be owner-token authored. patch fields: reset, enrolments[{domain,read,write}], widgetConsents[{widgetAddress,kind,enabled}] (the source hash is captured on the phone from the current widget, never supplied), fileIndex{enabled,roots,maximumFiles,extensions}. Optional expectedRevision CAS from dataSurfaceGet. Disabling the file index destroys the stored index.

MCP: [`frecency_data_surface_update`](command-reference.md#frecency_data_surface_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dataSurfaceUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceInfo

Read the running package, version, process and launcher instance, plus Android device information.

MCP: [`frecency_device_info`](command-reference.md#frecency_device_info). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceInfo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceState

Read screen, battery, charging, audio, network, RAM, storage and CPU samples. System CPU may be unavailable under Android restrictions.

MCP: [`frecency_device_state`](command-reference.md#frecency_device_state). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceState` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## diagnostics

Read local control-plane diagnostics.

MCP: [`frecency_diagnostics`](command-reference.md#frecency_diagnostics). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.diagnostics` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## diagnosticsBundle

One redacted diagnostics bundle (256 KiB hard cap): status, listener and tsnet projections, launcher log tail, newest crash log. Components the caller may not read are omitted explicitly, never silently included. Never contains the config document, tokens, screenshots, file contents, absolute paths or the tsnet auth URL. diagnostics.read; not safe-mode allowed.

MCP: [`frecency_diagnostics_bundle`](command-reference.md#frecency_diagnostics_bundle). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.diagnosticsBundle` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## displayScreenshot

Capture the visible Android display, including other apps, through owner-enabled Accessibility on Android 11+. Secure windows and system rate limits still apply.

MCP: [`frecency_display_screenshot`](command-reference.md#frecency_display_screenshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.displayScreenshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dndGet

Read the Do Not Disturb interruption filter (all, priority, none, alarms), whether notification-policy access is granted, whether DND can be set, and the Settings recovery action when access is ungranted. ACCESS_NOTIFICATION_POLICY is special access: owner-granted and revocable in Android Settings, default ungranted, and it grants no notification content access. Needs explicit command.dndGet or device.read.v2.

MCP: [`frecency_dnd_get`](command-reference.md#frecency_dnd_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dndGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dndSet

Set the Do Not Disturb interruption filter (all, priority, none, alarms). Requires owner-granted notification-policy access; without it the result is permission_required with the Settings recovery action and nothing changes. Outcomes: applied (verified by re-read), requested, permission_required, unavailable. Explicit command.dndSet grant only; no bundle includes it. Blocked in safe mode.

MCP: [`frecency_dnd_set`](command-reference.md#frecency_dnd_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dndSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumerAck

Persist your actor-namespaced named consumer cursor after successful handling. Cursor must not move backwards or beyond the last dispatched event. Does not run actions. Requires the matching explicit operation grant, events.read.v2, for scoped clients.

MCP: [`frecency_event_consumer_ack`](command-reference.md#frecency_event_consumer_ack). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumerAck` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumerForget

Delete one of your actor-namespaced consumers' acknowledgements. A subsequent read starts at zero and may report an expired history gap. Requires the matching explicit operation grant, events.read.v2, for scoped clients.

MCP: [`frecency_event_consumer_forget`](command-reference.md#frecency_event_consumer_forget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumerForget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumerRead

Read durable events after a named consumer's last acknowledged cursor. Reading never acknowledges. Consumers are actor-namespaced for every non-owner. Feed types are filtered by grant epoch: legacy events.read/explicit/commandAudit holders never receive T2 change-feed types, events.read.v2/commandChangeFeed alone sees only journal-always metadata, both epochs see the full journal. Inspect historyGap before continuing.

MCP: [`frecency_event_consumer_read`](command-reference.md#frecency_event_consumer_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumerRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumersList

List your actor-namespaced durable named event consumer cursors (owner sees all). Requires the matching explicit operation grant, events.read.v2, for scoped clients.

MCP: [`frecency_event_consumers_list`](command-reference.md#frecency_event_consumers_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumersList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventJournalConfigure

Adjust durable replay count, byte and age limits. Defaults are 2048 events, 8 MiB and 60 minutes. Lower limits immediately evict old history; limits persist across process death. Does not change native sensor/location subscriptions.

MCP: [`frecency_event_journal_configure`](command-reference.md#frecency_event_journal_configure). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventJournalConfigure` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventJournalRead

Replay actual automation events after cursor in the required journalId epoch, filtered by grant epoch (legacy holders never receive T2 change-feed types; change-feed-only holders see journal-always metadata only). Optional exact eventTypes filters, bounded long polling and pagination work across every ordinary binding. Known content fields and location coordinates are stripped recursively before journaling. Inspect historyGap/lostEvents and per-event omitted markers. Current Android source access is rechecked before returning retained payloads.

MCP: [`frecency_event_journal_read`](command-reference.md#frecency_event_journal_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventJournalRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventJournalStatus

Read durable automation-event replay epoch, cursors, retention and memory limits. Reading does not activate native subscriptions.

MCP: [`frecency_event_journal_status`](command-reference.md#frecency_event_journal_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventJournalStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileIndexRebuild

Rebuild the metadata-only file index from the enrolled roots: bounded walk (maximumFiles, depth 12, visited and time caps, truncation reported), symlinks never followed, hidden entries skipped, the Frecency config tree and protected private roots pruned on canonical paths. Explicit command.fileIndexRebuild grant only; no bundle includes rebuild. Search the result with frecency_search_query collection=files (files.read.v2).

MCP: [`frecency_file_index_rebuild`](command-reference.md#frecency_file_index_rebuild). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileIndexRebuild` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileIndexStatus

Read file-index status: enabled, enrolled roots with per-root state/counts, indexed entry count, build time, staleness and truncation. Metadata only; the index never stores file contents. Needs files.read.v2 or the explicit command.fileIndexStatus grant. Works in safe mode.

MCP: [`frecency_file_index_status`](command-reference.md#frecency_file_index_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileIndexStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileList

List one directory page in filesystem enumeration order. Follow hasMore with offset plus the returned item count; directory changes can alter enumeration order. hash=true adds whole-file sha256 per regular file within the hash caps.

MCP: [`frecency_file_list`](command-reference.md#frecency_file_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileManage

Stat, copy one regular file, move without overwrite, explicitly delete, or search accessible files by literal name substring. Recursive deletion is preflighted, bounded and refuses symlinks and credential ancestors. Search does not follow symlinks. Android filesystem access applies.

MCP: [`frecency_file_manage`](command-reference.md#frecency_file_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.fileManage.action.stat` | action=stat | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.fileManage.action.copy` | action=copy | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.fileManage.action.move` | action=move | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.fileManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.fileManage.action.search` | action=search | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileMkdir

Create a directory wherever Frecency can write. Optionally create missing parents.

MCP: [`frecency_file_mkdir`](command-reference.md#frecency_file_mkdir). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileMkdir` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileRead

Read a bounded binary file chunk as base64. Follow nextOffset until eof is true. hash=true adds the whole-file sha256 regardless of offset/limit, capped at 32 MiB.

MCP: [`frecency_file_read`](command-reference.md#frecency_file_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileWrite

Create or explicitly overwrite a file at offset zero, or append a chunk only when offset equals its current size. Writing bytes does not directly execute them; changing watched app or configuration files can trigger reload and effects.

MCP: [`frecency_file_write`](command-reference.md#frecency_file_write). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileWrite` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## find

Find one node by its stable semantic ID.

MCP: [`frecency_find`](command-reference.md#frecency_find). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.find` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## frecencyExplain

Ranked launchable apps with the per-app score breakdown: score, rank, and components (launches, decayedLaunches, daysSinceLastUsed, foregroundMinutes, searchSelections, notifications, freqScore, recencyScore, fgScore, searchScore, notificationScore, burstScore, burstCapped, activeDays, boost, demotion, adjustment (negative-signal/cold-start/seasonal multiplier), pinned, tempPinned, dontLearn, excluded, hidden, archived) plus why-labels per app, suggestions (next-app strip prediction: package/kind/why/confidence), groups (aggregate frecency order), dockVariableSlot, and a shadowEval aggregate (walk-forward replay of the on-device launch log: Hit@4/8/16, MRR, regret, search-fallback, churn, plus pairedCandidates graphSingleTransition/graphPlusCategorySemantic per-trial paired Hit@4/Hit@8/MRR/top-8-churn meanDelta with 95% CI vs the shipped ranker on identical trials (hidden/dont-learn launches enter only as tail-clear markers, never as ranked candidates, counted events or trial targets; graphSingleTransition is the flip-gate arm, requiring at least 200 evaluated trials with ci95Low above 0 and top-8 churn within budget, while graphPlusCategorySemantic is labelled flipGateEligible false and excluded from the flip gate because current category labels applied to historical trials leak label information, so it is exploratory only; aggregates only, shadow-only, no live ranking change), plus coldStartPrior totals (hand-written domain prior measured in shadow only over the first 600 log events: Hit@1/Hit@3/coverage by earlier-event slice 0/1-4/5-19/20+ for noGraph, learnedOnly and learnedPlusPrior arms on search1/search2/surface candidate lists; totals only, no app names, no live ranking, label or category use)). Scoring is day-saturated with a capped two-timescale burst term. Launch counts derive from activity-resumed usage events over the configured window; without usage access scores fall back to pins/boosts/label with usageAvailable false. Eligible apps rank first (pins, then score); excluded apps follow, flagged. Optional query filters label/package. Non-owner daysSinceLastUsed/foregroundMinutes are whole units and scores are rounded to two decimals. Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.frecencyExplain or apps.read.v3.

MCP: [`frecency_frecency_explain`](command-reference.md#frecency_frecency_explain). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.frecencyExplain` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## frecencyGet

Read the effective frecency configuration with defaults merged: weights (frequency, recency, foreground, search, notification, burst), halfLifeDays, windowDays, pins (components, always first), tempPins (project tray with expiry), boosts, demotions, dontLearn, aliases, preset (stable/balanced/reactive/project) with effective burstCap/hysteresisMargin/churnBudgetPerDay, suggestionsEnabled, dockVariableSlotEnabled, chargingContext/bluetoothContext/calendarChip/unlockPageAutoSelect (opt-in, default off), negativeSignals/coldStartGrace/seasonalReactivation/providerConditionalRanking (default on), freeze window + frozen flag, tags, notes, smartGroups, savedSearches, exclusions (never on the frequent surface), archived (launcher-archived apps; see frecency_app_archive) and hidden (packages hidden from drawer, search, dock, group previews and catalogue), plus usageAvailable and signal availability. Pins/hidden are sensitive: needs explicit command.frecencyGet, launcher.read.v3 or launcher.edit.v4; launcher.read/v2 do not include it.

MCP: [`frecency_frecency_get`](command-reference.md#frecency_frecency_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.frecencyGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## frecencyUpdate

Validated partial update of the frecency configuration; patch fields replace, absent fields keep, weights merge per-key. Bounds: weights 0..10, halfLifeDays 0.25..90, windowDays 1..90, pins at most 64, tempPins at most 32 {pin,expiresAtEpochMilliseconds,tray?}, boosts at most 256 at 0..10, demotions at most 256 at 0..1, dontLearn at most 512, aliases at most 256 lowercase-token->package, hysteresisMargin 0..2, churnBudgetPerDay 0..32, suggestionsEnabled/dockVariableSlotEnabled booleans, exclusions/hidden/archived at most 512 (archived entries {packageName,archivedAtEpochMilliseconds,androidArchiveRequested?}). 0.54/0.58 fields omitted when default/empty for downgrade compatibility. Tranche D fields: chargingContext, bluetoothContext, calendarChip, unlockPageAutoSelect, unlockPageRules[{pageId,hourStart,hourEnd,charging?,priority?}], negativeSignals, coldStartGrace, seasonalReactivation, freezeStartedAtEpochMilliseconds+freezeUntilEpochMilliseconds+freezeLabel (travel/project freeze: no learning, no decay), tags{package:[tag]}, notes{package:note}, smartGroups[{name,query}], savedSearches[{name,query}], providerConditionalRanking. Simulate/propose: include simulate:true in the patch to get the diff, proposalId and rank movement without saving; apply by resending without simulate. Unknown packages are allowed and flagged in unknownPackages (apps get installed later). Journaled for undo. Hide is presentation, not access control: hidden apps stay launchable by explicit component. Needs explicit command.frecencyUpdate or launcher.edit.v4. Blocked in safe mode.

MCP: [`frecency_frecency_update`](command-reference.md#frecency_frecency_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.frecencyUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## gesturesGet

Read effective home gesture mappings (base, active profile override) for swipeUp, swipeDown, swipeLeft, swipeRight, doubleTapEmpty, longPressEmpty, twoFingerSwipeUp and twoFingerSwipeDown. Actions: none, openDrawer, openSearch, selectPage, switchProfile, launchApp, toggleDnd (fires only when the mapping was pinned by a DND-authorized save; config-file/backup mappings are inert), activateContextMode. Canvas swipes page (horizontal changes column, vertical changes row) whenever a neighbour page exists, yielding only to an explicit edgeOnly=false mapping; the drawer opens by swipe-up only from the dock/recents row, the bottom-edge zone, or the drawer button, never mid-canvas. Other gestures never fire over the dock, agent cards, chrome, or widgets (except bottom-zone swipeUp), nor over dialogs, the drawer, keyguard, editing or safe mode. Needs explicit command.gesturesGet, launcher.read.v4 or launcher.edit.v5.

MCP: [`frecency_gestures_get`](command-reference.md#frecency_gestures_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.gesturesGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## gesturesUpdate

Validated partial update: patch {mappings?{<gesture>:{kind,pageId?,profileId?,component?,modeId?,edgeOnly?} or null to clear}}. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.gesturesUpdate or launcher.edit.v5; introducing or changing a toggleDnd mapping additionally needs the owner or explicit command.dndSet (launcher.edit.v5 alone is denied).

MCP: [`frecency_gestures_update`](command-reference.md#frecency_gestures_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.gesturesUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## gridSet

Replace the page grid used by every page. Reflow widget rectangles to fit, relocate collisions and remove overflow items in saved order. Return the saved grid and evictedWidgets with pageId/id records. Evicting app shortcuts leaves their apps installed.

MCP: [`frecency_grid_set`](command-reference.md#frecency_grid_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.gridSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## homeGet

Read pages keyed by home alias, stable page ID, and H/V address, with each page's widget map. Quarantined items appear redacted (type quarantined, title Unavailable widget, no path/detail) plus quarantineDigest and a quarantined summary.

MCP: [`frecency_home_get`](command-reference.md#frecency_home_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.homeGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## htmlWidgetRendererCrash

Crash one rendered HTML widget through Android's documented WebView test URL, then report the normal renderer-loss recovery through local logs.

MCP: [`frecency_html_widget_renderer_crash`](command-reference.md#frecency_html_widget_renderer_crash). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.htmlWidgetRendererCrash` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## intent

Dispatch an Android activity or broadcast intent using the launcher app's permissions.

MCP: [`frecency_intent`](command-reference.md#frecency_intent). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.intent` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## intentCatalogue

Read-only intent catalogue as data: exported activities, deep-link intent filters (bounded resolution probes) or launcher shortcuts, optionally for one packageName, with query filter and paging. Discovery only; launching arbitrary exported activities is not granted by this tool. Package visibility is PackageManager-filtered (no QUERY_ALL_PACKAGES). Explicit command.intentCatalogue grant or apps.read.v2 only; apps.read is unchanged.

MCP: [`frecency_intent_catalogue`](command-reference.md#frecency_intent_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.intentCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## intentTyped

Send one explicit-component intent with typed extras (string/number/boolean/string-array, bounded). Owner-equivalent power: explicit command.intentTyped grant only, no bundle, denied to placed content; existing command.intent holders gain nothing. Flags are a closed allowlist (newTask, clearTop, singleTop); URI permission grants are never forwarded; components in Frecency's own package are refused; the target component must be exported.

MCP: [`frecency_intent_typed`](command-reference.md#frecency_intent_typed). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.intentTyped` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.intentTyped.kind.activity` | kind=activity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.intentTyped.kind.broadcast` | kind=broadcast | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobCancel

Cancel queued work or request interruption of running work. A running shell child process is destroyed (destroy, then destroyForcibly) before the worker is interrupted. Cancellation never rolls back side effects or guarantees that Android stopped an operation. Read jobStatus for the final outcome.

MCP: [`frecency_job_cancel`](command-reference.md#frecency_job_cancel). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobCancel` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobStart

Persist and run one ordinary Frecency command asynchronously. Required idempotencyKey prevents duplicate submissions. Results survive disconnect and process death; interrupted work is never replayed automatically. Poll jobStatus for the original complete response including permission recovery and, for shell/termuxRun, the live redacted stdoutTail. Jobs cannot start other jobs, change remote authentication, or run taskerPersist (interactive owner-visible UI).

MCP: [`frecency_job_start`](command-reference.md#frecency_job_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobStatus

Read persisted job state and its full original command response. interrupted means outcome unknown after process loss. No automatic retry. While running, shell/termuxRun jobs also return stdoutTail (live redacted trailing 8 KiB of combined output), stdoutTailTruncated, stdoutTotalBytes and lastOutputAtMs; the final redacted tail is retained on the terminal record. Termux output arrives at completion (no streaming); on the Google Play Termux build tailUnsupportedOnPlayTermux is true and no tail is produced.

MCP: [`frecency_job_status`](command-reference.md#frecency_job_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobsList

List retained job metadata newest first. Includes queued/running/completed/failed/cancelled/interrupted state and cancellation requests; results are read separately with jobStatus.

MCP: [`frecency_jobs_list`](command-reference.md#frecency_jobs_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launchApp

Launch an explicit app widget by semantic ID.

MCP: [`frecency_launch_app`](command-reference.md#frecency_launch_app). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launchApp` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launcherCatalogue

Read widget-library template packages (packageId, title, description, defaultSpan, heightMode), addable widget types, themes with the selected theme and its clean/modified/missing state, bundled/system/local font IDs and files, wallpaper files, and page/widget/title limits. Template source is not included; instantiate with frecency_add_widget packageId.

MCP: [`frecency_launcher_catalogue`](command-reference.md#frecency_launcher_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launcherCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launcherHandoff

Acknowledge, release listener ownership and launch an installed Frecency release/debug package. Same-package requests do nothing. Verify the target after reconnecting; failed startup retries the original listener configuration.

MCP: [`frecency_launcher_handoff`](command-reference.md#frecency_launcher_handoff). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launcherHandoff` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launcherLogsTail

Tail launcher logs, newest first, parsed and redacted at read time (auth URLs, signed-URL parameters, emails, phone numbers, tskey/JWT/bearer values and absolute paths are stripped). diagnostics.read. Filters: minLevel debug|info|warn|error, component exact, eventContains substring, since ISO instant.

MCP: [`frecency_launcher_logs_tail`](command-reference.md#frecency_launcher_logs_tail). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launcherLogsTail` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## layoutApply

Apply 1 to 64 layout operations (pageCreate/pageDelete/pageRename/pageMove/pageLock/setHomePage, widgetAdd html/appGroup/suggestions, widgetDelete/widgetPatch/widgetMove/widgetResize, gridSet, themeApply, selectPage) as one atomic save: in-memory transform, strict whole-result validation, mandatory expectedConfigRevision CAS (mismatch returns config_revision_conflict and saves nothing), one undo entry. dryRun returns the redacted diff against the CAS base and writes nothing. Any invalid operation saves nothing and names its index. Provider-widget add is excluded (owner bind approval is not atomic). Each operation is re-checked against its own command grant; needs explicit command.layoutApply or launcher.edit.v3. Refused with configuration_quarantined while any saved item is quarantined (broken and set aside); fix or remove them on Home first.

MCP: [`frecency_layout_apply`](command-reference.md#frecency_layout_apply). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.layoutApply` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## lifecycleStatus

Lifecycle health: listener state, watchdog last check/restarts/degraded, config/journal state and token expiry counts. Needs lifecycle.read or explicit grant.

MCP: [`frecency_lifecycle_status`](command-reference.md#frecency_lifecycle_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.lifecycleStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## limitsGet

Read launcher resource limits with the config revision. launcher.read.v5. Works in safe mode.

MCP: [`frecency_limits_get`](command-reference.md#frecency_limits_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.limitsGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## limitsSet

Update launcher resource limits. Sensitive and owner-only: explicit grants are inert for scoped tokens. fields: maxConfigBytes, maxComponentCharacters, maxHtmlWidgetDocumentBytes, maxHtmlWidgetsPerPage, maxIdentifierCharacters, maxPages, maxTextCharacters, maxTitleCharacters, maxWidgetsPerPage. Whole-config validation applies, so existing content must still fit. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`frecency_limits_set`](command-reference.md#frecency_limits_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.limitsSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerHeal

Manually rebind both control listeners to the configured address/ports (never widening the bind, auth interlock unchanged) and return listener health. The watchdog already heals automatically with bounded backoff and a crash-loop degraded state; this is the explicit retry. Explicit grant only.

MCP: [`frecency_listener_heal`](command-reference.md#frecency_listener_heal). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerHeal` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerKeepaliveGet

Read whether the foreground-service keepalive that holds Frecency at foreground importance for the MCP and WebSocket listeners is enabled, whether it is running, and whether the listeners themselves are up. The keepalive only protects the process; the listeners live in the home activity.

MCP: [`frecency_listener_keepalive_get`](command-reference.md#frecency_listener_keepalive_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerKeepaliveGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerKeepaliveSet

Enable or disable the foreground-service keepalive (ongoing notification) that keeps the MCP and WebSocket listeners reachable while other apps are foreground. Disabling stops the service immediately and persists; Android may then kill the listeners until Home is reopened. Enabling starts it while the listeners are up. Also available in control settings and from the notification Stop action.

MCP: [`frecency_listener_keepalive_set`](command-reference.md#frecency_listener_keepalive_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerKeepaliveSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerStatus

Control listener status: configured vs applied vs live accepting per plane (websocket/mcp/http), bind refusal for non-loopback, keepalive, watchdog, tsnetSplitBrain (tailnet node running while a loopback listener is dead) and remote-auth booleans. No file paths. diagnostics.read; works in safe mode.

MCP: [`frecency_listener_status`](command-reference.md#frecency_listener_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## loggingGet

Read launcher logging configuration (level, retention, size cap) with the config revision. launcher.read.v5. Works in safe mode.

MCP: [`frecency_logging_get`](command-reference.md#frecency_logging_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.loggingGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## loggingSet

Update launcher logging configuration. launcher.edit.v6. fields: level debug|info|warn|error, retentionDays 1..90, maxTotalBytes 65536..134217728. Hard caps are enforced server-side. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`frecency_logging_set`](command-reference.md#frecency_logging_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.loggingSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## longPress

Long press one semantic ID.

MCP: [`frecency_long_press`](command-reference.md#frecency_long_press). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.longPress` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## museOpen

Open Muse: launch; shareText/processText to Muse's exported handlers when one exists; deepLink expands the owner-configured template (bridgesUpdate muse{deepLinkTemplate}) with chatId/text and resolves it package-pinned to Muse only; dictate starts the system speech recognizer and hands the transcript to Muse; askNotification posts Frecency's Ask-Muse notification (type/dictate/open actions). Every unavailable surface falls back to a plain launch or reports why, never a claimed success. Requires the Muse bridge enabled on the phone. Explicit command.museOpen grant only.

MCP: [`frecency_muse_open`](command-reference.md#frecency_muse_open). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.museOpen` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.launch` | action=launch | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.shareText` | action=shareText | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.processText` | action=processText | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.deepLink` | action=deepLink | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.dictate` | action=dictate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.askNotification` | action=askNotification | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## museStatus

Muse app presence as verified at runtime: installed, version, launchable, exported SEND/PROCESS_TEXT/VIEW handlers in the Muse package, bridge enabled, whether an owner-configured chat deep-link template is set, dictation recognizer availability and Ask-Muse notification state. No Muse API or deep-link scheme is assumed or invented: deep links use only the owner's template, resolved package-pinned. Explicit command.museStatus grant only.

MCP: [`frecency_muse_status`](command-reference.md#frecency_muse_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.museStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## nativeDataStatus

Discover direct Android data resources, columns, operations and permission state. No UI automation or root.

MCP: [`frecency_native_data_status`](command-reference.md#frecency_native_data_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.nativeDataStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## notificationManage

Dismiss or snooze an active notification, or submit a free-form inline reply (messaging: the reply is sent as the owner) through a short-lived bound action token from notificationsList.actions. Dismiss/snooze require the app to be action-allowed and reply requires it to be reply-allowed in the private per-app notification policy, plus the phone-only second gate; Android listener access alone is not sufficient. Submission does not confirm remote delivery.

MCP: [`frecency_notification_manage`](command-reference.md#frecency_notification_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.notificationManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.notificationManage.action.dismiss` | action=dismiss | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.notificationManage.action.snooze` | action=snooze | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.notificationManage.action.reply` | action=reply | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## notificationsImportant

Narrow important-notifications projection: policy-filtered (metadata-only by default, full only for owner-opted apps, hidden apps excluded), no action tokens. Placed widgets may call it only when their widget address is owner-enrolled in Privileged settings; other actors need the explicit command.notificationsImportant grant. Requires the phone-only notification gate.

MCP: [`frecency_notifications_important`](command-reference.md#frecency_notifications_important). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.notificationsImportant` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## notificationsList

Read current notifications directly through the enabled notification listener, including bounded text and short-lived action tokens.

MCP: [`frecency_notifications_list`](command-reference.md#frecency_notifications_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.notificationsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## openAutomationSetup

Open the native Frecency Automation access sheet so the phone owner can grant the Android access a denied action needs.

MCP: [`frecency_open_automation_setup`](command-reference.md#frecency_open_automation_setup). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.openAutomationSetup` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## ownShortcutsPublish

Publish Frecency's own dynamic shortcuts (closed kinds: home, drawer, askMuse, askMuseVoice, askMuseType, shareInbox, bridges) or clear them with an empty list. Owner-only and non-delegable. Shortcut intents carry only the closed kind; no caller text or arbitrary component can ride a published shortcut.

MCP: [`frecency_own_shortcuts_publish`](command-reference.md#frecency_own_shortcuts_publish). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.ownShortcutsPublish` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## packageInfo

Read installed version and launch component through Android PackageManager without shell privileges.

MCP: [`frecency_package_info`](command-reference.md#frecency_package_info). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.packageInfo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## pageManage

Page structure management. action create: optional pageId reference page (default selected), title, axis horizontal|vertical (default horizontal) and side before|after (default after); the new empty page is selected. delete: pageId and confirm true; refuses the last page, a locked page, or a page containing a locked widget; widgets on the page are deleted with it. rename: pageId and title. move: pageId and direction left|right|up|down, swapping with the neighbouring page. lock: pageId and locked. setHome: pageId. Locked pages refuse rename, move and delete. Blocked in safe mode. Returns the page record with address, position, lock, home/selected state and counts. Page moves change widget addresses; rediscover them with frecency_home_get.

MCP: [`frecency_page_manage`](command-reference.md#frecency_page_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.pageManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.create` | action=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.rename` | action=rename | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.move` | action=move | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.lock` | action=lock | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.setHome` | action=setHome | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyConfirm

Approve or deny a pending policy owner-confirmation. Phone UI only; approvals are single-use, bound to the exact actor and canonical arguments, and expire in 120 seconds.

MCP: [`frecency_policy_confirm`](command-reference.md#frecency_policy_confirm). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyConfirm` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.policyConfirm.decision.approve` | decision=approve | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.policyConfirm.decision.deny` | decision=deny | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyGet

Read the owner policy document (restrict-only rules), its revision, degraded state and pending confirmations. Owner only; policy state is private and excluded from backup, sync and undo.

MCP: [`frecency_policy_get`](command-reference.md#frecency_policy_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policySimulate

Dry-run/explain a policy decision for a command type or automation action, optionally as another actor kind with hypothetical context overrides or a hypothetical document. Overrides are labelled hypothetical and can never authorise a real call. Owner only.

MCP: [`frecency_policy_simulate`](command-reference.md#frecency_policy_simulate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policySimulate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyUpdate

Replace the owner policy document under compare-and-swap: expectedRevision must match the current revision from frecency_policy_get. Rules only ever restrict existing grants; they cannot grant or widen access. Owner only; emergencyDisabled is sensitive admin (owner token allowed).

MCP: [`frecency_policy_update`](command-reference.md#frecency_policy_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyValidate

Validate a candidate policy document without storing it: errors, warnings (including automation-action twins a command rule does not cover) and the revision it would have. Owner only.

MCP: [`frecency_policy_validate`](command-reference.md#frecency_policy_validate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyValidate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedGet

Read privileged surface state: accessibility/notification/Shizuku gates and epochs, dormant-holder suspension, and the per-app notification policy with migration proposals. Owner-only and non-delegable: explicit command.privilegedGet grants are inert. Works in safe mode.

MCP: [`frecency_privileged_get`](command-reference.md#frecency_privileged_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedUpdate

Update privileged surface state. Owner-only. Gate enablement, dormant-holder reaffirmation and reset are phone-only enrolment acts refused for owner tokens and jobs; notification policy is sensitive admin (owner token allowed). patch fields: reset, accessibility{enabled}, notification{enabled}, shizuku{enabled}, notificationPolicy{defaultMode,apps,replyAllowedApps,actionAllowedApps,mediaAllowedApps,importantWidgetAddresses}, reaffirmHolders (feature:holder ids). Optional expectedRevision CAS from privilegedGet. Enabling a gate bumps its dormant-grant epoch: pre-existing scoped holders are suspended until reaffirmed on the phone.

MCP: [`frecency_privileged_update`](command-reference.md#frecency_privileged_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## profileSwitch

Switch the active profile in one journaled config revision: active profile, its selected/home page and its theme apply together. dryRun returns the diff and writes nothing. Optional expectedConfigRevision CAS. Emits profileChanged. Blocked in safe mode unless dryRun. Needs explicit command.profileSwitch or launcher.edit.v5.

MCP: [`frecency_profile_switch`](command-reference.md#frecency_profile_switch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.profileSwitch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## profilesList

List layout profiles (named views over the shared page set): id, title, pageIds, homePageId, selectedPageId, optional themeId/dock/gesture overrides, active profile, unassigned pages, and whether profiles are materialized (absent namespace means one implicit all-pages default profile). Pages outside the active profile are hidden from paging but remain editable; explicit selectPage to a hidden page still renders it. Needs explicit command.profilesList, launcher.read.v4 or launcher.edit.v5.

MCP: [`frecency_profiles_list`](command-reference.md#frecency_profiles_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.profilesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## profilesUpdate

Validated partial update: patch {upsert?[profile], delete?[profileId], activeProfileId?, saveCurrentAs?{id,title}}. First update materializes the implicit default profile. Deleting the active profile requires setting another active profile in the same patch; deleting every profile is rejected. Profile pageIds must exist; unassigned pages stay listed, never silently dropped. An upsert removing the selected/home page repairs the top-level selection into the active profile. Introducing a toggleDnd gesture override additionally needs the owner or explicit command.dndSet. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.profilesUpdate or launcher.edit.v5.

MCP: [`frecency_profiles_update`](command-reference.md#frecency_profiles_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.profilesUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## providerCatalogue

List installed Android app-widget providers with provider component, package, label, description, minimum and target-cell sizes, and configurable/reconfigurable flags. Optional query filters on label and package; offset/limit page the result (follow nextOffset while hasMore).

MCP: [`frecency_provider_catalogue`](command-reference.md#frecency_provider_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.providerCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## providerManage

action add: provider component from frecency_provider_catalogue, optional pageId (default selected) and title. Binding or provider configuration may need the phone owner's approval, so the result state is added, bind_approval_pending or configuration_pending; verify with frecency_home_get before claiming the widget exists. Only one provider add may be pending. action reconfigure: widgetAddress of a provider widget with a configuration activity; opens it on the phone and reports configuration_pending. Locked pages/widgets refuse. The echoed provider component (and default title on add) is null for a hidden provider without hidden authority. Blocked in safe mode.

MCP: [`frecency_provider_manage`](command-reference.md#frecency_provider_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.providerManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.providerManage.action.add` | action=add | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.providerManage.action.reconfigure` | action=reconfigure | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAccessInfo

Read the verified caller identity, effective grants, expiresAt and requestsPerMinute. Local owner bindings need no bearer token. Does not return credentials or verifiers.

MCP: [`frecency_remote_access_info`](command-reference.md#frecency_remote_access_info). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAccessInfo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAuthDisable

Pause remote access: every remote caller is refused (fail closed, never headerless) while the verifier and all access tokens are retained intact for resume. Pausing never requires revoking tokens; only clearing authentication on the phone does.

MCP: [`frecency_remote_auth_disable`](command-reference.md#frecency_remote_auth_disable). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAuthDisable` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAuthEnable

Resume remote access: require the existing phone-configured bearer authentication and access tokens (kept intact while paused) on both remote control planes.

MCP: [`frecency_remote_auth_enable`](command-reference.md#frecency_remote_auth_enable). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAuthEnable` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAuthStatus

Read remote WebSocket and MCP bearer-auth state without exposing its verifier.

MCP: [`frecency_remote_auth_status`](command-reference.md#frecency_remote_auth_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAuthStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteTokens

Remote access-token administration. Explicit command/action grants can delegate these operations. Creating/updating/rotating credentials can confer full owner authority. catalog lists finite permission grants. list returns metadata; create requires name and permissions and returns its generated token once. update requires id and optional name/permissions/enabled/expiry/rate rules; rotate requires id and returns a replacement token once, invalidating the previous secret immediately; revoke requires id. Optional expiresAt is epoch milliseconds (0 means none), requestsPerMinute is 0..10000 (0 means unlimited). Authentication must be enabled before a remote caller creates tokens; the phone owner may administer tokens while paused. Pausing authentication (remoteAuthDisable / MCP tile) keeps every token intact and refuses all remote callers until resumed; only clearing authentication on the phone requires revoking tokens first. Local owner bindings, full-owner credentials and explicit remoteTokens operation grants can administer tokens.

MCP: [`frecency_remote_tokens`](command-reference.md#frecency_remote_tokens). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteTokens` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.remoteTokens.action.catalog` | action=catalog | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.remoteTokens.action.list` | action=list | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.remoteTokens.action.create` | action=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.remoteTokens.action.update` | action=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.remoteTokens.action.revoke` | action=revoke | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.remoteTokens.action.rotate` | action=rotate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## requestDeviceAccess

Ask the phone owner to grant one deviceAccess requirement from automationStatus. Posts a targeted notification and consent prompt. Never grants automatically or retries the blocked operation. Read state and notificationPosted before telling the user to check the phone.

MCP: [`frecency_request_device_access`](command-reference.md#frecency_request_device_access). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.requestDeviceAccess` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## reset

Restore the bundled Frecency configuration while retaining permitted unknown root namespaces. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace. While quarantined, owner + discardQuarantined=true required, raw archived first.

MCP: [`frecency_config_reset`](command-reference.md#frecency_config_reset). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.reset` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## resourceControl

Stop one resource: target widget disables future configuration work. Supply target, id and pageId. target activation is the explicit owner-only activation action: units lists exact inactive unit keys (widget:<id> from automationStatus.inactiveUnitDetails) to pin; expectedHashes maps each unit key to the currentHash reviewed and refuses the whole request if a unit changed since review; scoped tokens and placed content can never activate, and saving configuration never pins. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`frecency_resource_control`](command-reference.md#frecency_resource_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.resourceControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.resourceControl.target.widget` | target=widget | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.resourceControl.target.activation` | target=activation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## resourceUsage

Read measured process CPU/RAM/storage, UID network counters and command executor CPU grouped by actor. Explicitly excludes unmeasurable per-widget battery and WebView CPU attribution. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`frecency_resource_usage`](command-reference.md#frecency_resource_usage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.resourceUsage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## restart

Acknowledge, then recreate the launcher and listeners without killing the process or changing saved configuration. Reconnect and verify a new instanceId through frecency_device_info. safeMode true restarts into safe mode (bundled home page only, mutations blocked except recovery) and needs the explicit launcher.safeMode grant; a plain restart, including leaving safe mode with safeMode false, needs the explicit command.restart grant. Neither is part of launcher.edit.

MCP: [`frecency_restart`](command-reference.md#frecency_restart). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.restart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## roleRequest

Request the HOME role through the system dialog (owner confirms on the phone; result is requested, then verified by re-reading the holder). Only HOME is requestable by Frecency; assistant/sms/browser/dialer require component sets Frecency does not declare and must not declare merely to request roles, so those open the default-apps Settings screen and report settings_opened. Explicit command.roleRequest grant only.

MCP: [`frecency_role_request`](command-reference.md#frecency_role_request). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.roleRequest` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.roleRequest.role.home` | role=home | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.roleRequest.role.sms` | role=sms | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.roleRequest.role.browser` | role=browser | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.roleRequest.role.dialer` | role=dialer | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.roleRequest.role.assistant` | role=assistant | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## rolesList

RoleManager roles relevant to a launcher (home, sms, browser, dialer, assistant) with current holder package, whether Frecency holds/is eligible, and honest unknown where Android restricts holder reads. Explicit command.rolesList grant or apps.read.v4.

MCP: [`frecency_roles_list`](command-reference.md#frecency_roles_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.rolesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## screenshot

Capture a bounded PNG of the launcher.

MCP: [`frecency_screenshot`](command-reference.md#frecency_screenshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.screenshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## scrollBy

Scroll the selected page by an exact pixel delta.

MCP: [`frecency_scroll_by`](command-reference.md#frecency_scroll_by). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.scrollBy` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## scrollTo

Scroll the selected page to a semantic ID.

MCP: [`frecency_scroll_to`](command-reference.md#frecency_scroll_to). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.scrollTo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchCollections

List local search collections and document counts. docs and tools are protected, rebuilt from the installed APK. Other collections contain only explicitly indexed owner content.

MCP: [`frecency_search_collections`](command-reference.md#frecency_search_collections). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchCollections` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchIndex

Atomically upsert, remove or clear owner search documents. Reserved docs/tools collections cannot be changed. Upsert replaces IDs and accepts at most 32 documents with id, title, text and optional aliases/uri. Remove requires ids; clear removes one collection. Search indexes do not crawl files or private data. Maximum 2000 documents per custom collection, 10000 overall. Mutations are unavailable in read-only mode.

MCP: [`frecency_search_index`](command-reference.md#frecency_search_index). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchIndex` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.searchIndex.action.upsert` | action=upsert | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.searchIndex.action.remove` | action=remove | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.searchIndex.action.clear` | action=clear | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProviderExecute

Execute one result by providerId and actionId from frecency_search_providers_query; pass the same query for the web provider. Revalidated at fire time (provider still enabled, custom action still defined, app still installed and not hidden). File results are informational and return unsupported. Outcomes are honest: launched, requested, unsupported, unavailable or permission_required, never a claimed success that did not happen. Explicit command.searchProviderExecute grant only.

MCP: [`frecency_search_provider_execute`](command-reference.md#frecency_search_provider_execute). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProviderExecute` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProvidersGet

Read the ordered search provider registry (apps, contacts, files, web, settings, actions) with enabled state, privacy class (localOnly, localOnlySensitive, queryLeavesDeviceOnExecute), availability and reason, plus custom action titles/aliases. File roots and the web template are private state: bundle holders see counts/redaction only; owner and explicit command.searchProvidersGet holders see values. Custom action intent payloads are never returned. Contacts/files are disabled by default; contacts is unavailable in the hardened build (no contacts permission declared). Needs explicit command.searchProvidersGet, launcher.read.v4 or launcher.edit.v5.

MCP: [`frecency_search_providers_get`](command-reference.md#frecency_search_providers_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProvidersGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProvidersQuery

Run one query across enabled providers and return ranked results (exact title, prefix, alias, substring, subtitle, web last; frecency score and provider order break ties within a tier). Search grammar: scope prefixes a:/g:/s:/>/c:/f:/e:/? narrow kinds (e: calendar events; calendar provider is opt-in via searchProvidersUpdate and needs calendar enrolment + READ_CALENDAR + calendar.read authority; contacts rows include call/message actions resolved at execute; files include MediaStore rows only under explicit file roots; matching is transliteration/pinyin/typo tolerant; provider order is query-class conditional when enabled, tier still dominates; saved searches and smart groups appear as Actions rows) (n: notifications parses but reports unavailable, deferred for privacy), -exclude, exact-phrase quotes, in:group and tag:name filter; app shortcuts appear as Actions results (shortcut:<package>/<id>) and settings match by fuzzy index plus synonyms. Results carry providerId, providerKind, actionId, title, subtitle, tier and score only; custom intent payloads are never returned and custom-action subtitles name the destination scheme class only (the owner drawer names the exact destination, so a spoofed title cannot present as an app or Settings result). Contacts/files providers are skipped with grant_required unless the caller also holds contacts/files authority. The web provider matches locally; the query leaves the device only on execute. Explicit command.searchProvidersQuery grant only; no bundle includes it.

MCP: [`frecency_search_providers_query`](command-reference.md#frecency_search_providers_query). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProvidersQuery` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProvidersUpdate

Validated partial update: patch {providers?[{id,kind,enabled,title}], customActions?[{id,title,aliases,intentAction,data}] or null, fileRoots?[absolute paths], webSearchUrlTemplate? (https URL containing {query}, plain host, no userinfo)}. Custom actions, file roots and the web template are private security-policy state, never written to the public config document; writing them needs the owner or explicit command.searchProvidersUpdate plus command.searchProviderExecute (launcher.edit.v5 edits provider enable/order only). Custom actions are a closed allowlist: VIEW with https/http/geo/market data, DIAL with tel data, SENDTO with mailto/sms/smsto data; data is required and shape-checked, no component or extras, no direct-call/settings/share actions. File roots are canonicalized and app-private/system roots are rejected. Optional expectedConfigRevision CAS. Journaled for undo (config part). Blocked in safe mode. Needs explicit command.searchProvidersUpdate or launcher.edit.v5.

MCP: [`frecency_search_providers_update`](command-reference.md#frecency_search_providers_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProvidersUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchQuery

Search offline collections with weighted BM25, exact identifier boosts, prefixes, authored aliases and bounded typo correction. No model or network. collection defaults to docs; tools returns current input schemas permitted by trusted turn access; files searches the metadata-only file index (files.read.v2, name/path/size/mtime, never contents). Results include excerpts and IDs for searchRead. Plain text only, no SQL or FTS operators. Follow total/hasMore with limit and offset.

MCP: [`frecency_search_query`](command-reference.md#frecency_search_query). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchQuery` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchRead

Read the full text of one exact search result ID in a collection. docs is the default. tools returns a live contract only when permitted by trusted turn access. Never reads paths or external URLs.

MCP: [`frecency_search_read`](command-reference.md#frecency_search_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## selectPage

Select one page by its stable ID.

MCP: [`frecency_select_page`](command-reference.md#frecency_select_page). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.selectPage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sequence

Execute 1 to 64 allowlisted steps locally on the phone in one round trip, each step {type, request, delayMs?} with delayMs 0..10000 before that step (total delay capped at 60000). Inner types: selectPage, tap, longPress, setText, scrollBy, scrollTo, launchApp, appAction launch/appInfo, pageManage, widgetManage, addWidget, gridSet, widgetMove, widgetResize, themeApply, layoutApply, accessibilityAction, accessibilityGlobalAction, accessibilityGesture, notificationManage. Every step is grant/policy pre-checked under your actor before the first executes, then dispatched through the full pipeline with its own execution identity. Stops at the first failure unless continueOnError is true. Closed loop (0.60): each action ack includes foregroundPackage observed after the step; verify/waitFor steps {type:verify|waitFor, request:{expectPackage?, expectScreen?, expectPageId?, expectText?, expectTextAbsent?, expectContentDescription?, expectViewId?, expectWindowClass?, expectNodeCountAtLeast?, expectShadeOpen?, expectKeyboardVisible?, timeoutMs? 0..30000 default 3000, captureScreenshot?}} poll actual state (tree predicates on visible nodes, shade/keyboard from window list; unavailable evidence never passes) and fail the sequence at that index with expected vs actual plus a capped accessibility-tree capture (failure only, never on success; screenshot is launcher-window-only so captureScreenshot reports unavailable with the tree summary). Returns one compact result with a slim ack per step. Needs explicit command.sequence plus each inner command grant; no bundle includes it.

MCP: [`frecency_sequence`](command-reference.md#frecency_sequence). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sequence` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## setText

Set an editable text input or text widget by semantic ID.

MCP: [`frecency_set_text`](command-reference.md#frecency_set_text). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.setText` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shareInboxList

List pending received shares (owner-only): metadata, text digest and, for the owner, bounded text. Streams stay in private storage until forwarded or discarded; expiry is 24 h.

MCP: [`frecency_share_inbox_list`](command-reference.md#frecency_share_inbox_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shareInboxList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shareInboxManage

Forward a received share to an allowlisted destination, save it as a searchable note, or discard it (owner-only). Forwarding re-shares Frecency's own copy; the sender's URI grant is never forwarded. Streams are never auto-forwarded.

MCP: [`frecency_share_inbox_manage`](command-reference.md#frecency_share_inbox_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shareInboxManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.shareInboxManage.action.forward` | action=forward | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.shareInboxManage.action.discard` | action=discard | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.shareInboxManage.action.saveNote` | action=saveNote | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shareSend

Send text and/or files through ACTION_SEND/SEND_MULTIPLE to an allowlisted destination, the system chooser, or (owner only) an explicit package/component. Scoped callers must use a destinationId from the private allowlist or the chooser; explicit targets are owner-only, so a scoped grant cannot exfiltrate to an arbitrary app. URIs must be content:// or a /sdcard path; files are copied to Frecency's own outbox and re-shared under its FileProvider with a read grant — private filesDir paths are refused and sender grants are never forwarded. Requires the share bridge enabled. Explicit command.shareSend grant only.

MCP: [`frecency_share_send`](command-reference.md#frecency_share_send). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shareSend` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shell

Run a shell command. backend selects the identity: app (launcher user, default), root (su, behind the phone-only Root gate in Frecency Settings, Root access), or shizuku (ADB shell uid 2000 via the owner-gated Shizuku bridge; refused when the bridge is disabled, not running, ungranted, or root-mode). Without backend, root=true means su and root absent/false means the app user. Root and Shizuku runs are capped at 120s and 256KiB output and refuse plainly destructive package/device commands.

MCP: [`frecency_shell`](command-reference.md#frecency_shell). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shell` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionForget

Remove one terminal shell session and its retained output. Refuses active sessions; stop and observe completion first.

MCP: [`frecency_shell_session_forget`](command-reference.md#frecency_shell_session_forget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionForget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionRead

Read retained shell events from an integer cursor. Follow nextCursor/hasMore; historyGap/lostEvents exposes overwritten history. Optional waitMilliseconds long-polls for an event or completion. Pages also respect the shared response-byte budget.

MCP: [`frecency_shell_session_read`](command-reference.md#frecency_shell_session_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionStart

Start a process-owned shell session using the existing shell-stream runner. Read incremental events from any ordinary binding, including HTML widgets, after transport disconnects. root defaults false (app sandbox); set true only for explicit root. Output history is bounded and gaps are explicit. Sessions end with the app process.

MCP: [`frecency_shell_session_start`](command-reference.md#frecency_shell_session_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionStop

Request cancellation of one process-owned shell session. Read until active=false and inspect the terminal event. Cancellation does not roll back side effects.

MCP: [`frecency_shell_session_stop`](command-reference.md#frecency_shell_session_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionsList

List process-owned active and retained terminal shell sessions, newest first, without output contents.

MCP: [`frecency_shell_sessions_list`](command-reference.md#frecency_shell_sessions_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellStream

Stream command output through SSE log notifications. Opt in with params._meta io.modelcontextprotocol/logLevel=info. timeoutMilliseconds=0 runs until cancellation. Runs in the app sandbox by default (root=false); pass root=true for su (requires the phone-only Root gate on in Frecency Settings, Root access).

MCP: [`frecency_shell_stream`](command-reference.md#frecency_shell_stream). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellStream` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellStreamStop

Stop a stream owned by the same MCP session.

MCP: [`frecency_shell_stream_stop`](command-reference.md#frecency_shell_stream_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellStreamStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shortcutLaunch

Launch one app shortcut via LauncherApps.startShortcut, re-checking shortcut-host permission and hidden authority at launch time. Explicit command.shortcutLaunch grant or apps.launch.v2.

MCP: [`frecency_shortcut_launch`](command-reference.md#frecency_shortcut_launch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shortcutLaunch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shortcutPin

Pin or unpin one app shortcut for this launcher via LauncherApps.pinShortcuts (shortcut-host permission required). Pinned state is Android state; the catalogue reports it. placeTile=true (with pinned=true) also places a pinned-shortcut home tile on the selected page (deduped; first free cell) that launches the shortcut, falling back to the app with a toast if it disappears. Explicit command.shortcutPin grant only.

MCP: [`frecency_shortcut_pin`](command-reference.md#frecency_shortcut_pin). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shortcutPin` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## snapshot

Read the current semantic launcher UI tree.

MCP: [`frecency_snapshot`](command-reference.md#frecency_snapshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.snapshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## stateDiff

Diff two of your state snapshots (fromId/toId) or two client-supplied documents (from/to, each capped at 256 KiB). Stored snapshots are re-filtered under your current authority before diffing; without hidden authority, aggregate apps/notifications counts in stored snapshots null out when a hide list applies (truncated per-package detail cannot subtract a hidden package exactly). Output is capped and reports truncated plus per-cap counts. Explicit command.stateDiff grant only.

MCP: [`frecency_state_diff`](command-reference.md#frecency_state_diff). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.stateDiff` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## stateSnapshot

Capture a bounded, actor-bound state snapshot (device, launcher, foreground, notifications counts, apps) filtered by the caller's authority at capture time and re-filtered on read. Returns snapshotId and the captured sections; pass baselineId to also diff against an earlier snapshot of yours. Stored privately, capped and expiring. Explicit command.stateSnapshot grant only.

MCP: [`frecency_state_snapshot`](command-reference.md#frecency_state_snapshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.stateSnapshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tap

Tap one actionable semantic ID.

MCP: [`frecency_tap`](command-reference.md#frecency_tap). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tap` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerDelete

Delete one prefix-named Tasker task/profile via the vendored proxy. Same gates and explicit command.taskerDelete grant as taskerPut. Snapshot-before-delete and diff checks apply; deleting a task that a profile references as entry/exit refuses rather than leaving a dangling reference. dryRun returns the diff without applying. persisted=false always (see taskerPut).

MCP: [`frecency_tasker_delete`](command-reference.md#frecency_tasker_delete). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerDelete` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerExport

Snapshot the full Tasker configuration (token redacted) to a private Frecency file via the vendored proxy; returns path, sha256, byte count and entity counts, never inline XML. Keeps the last 10 exports. Requires the phone-only Tasker gate on and a paired token. Explicit command.taskerExport grant only; no bundle. Shared-storage backup file handling as in taskerList.

MCP: [`frecency_tasker_export`](command-reference.md#frecency_tasker_export). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerExport` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerGet

Read one Tasker entity (project/profile/task/scene by exact name or id) as XML via the vendored proxy, size-capped inline (default 256 KiB, max 1 MiB; over-cap returns summary only, use taskerExport). The proxy token is redacted from returned XML. Requires the phone-only Tasker gate on and a paired token. Explicit command.taskerGet grant only; no bundle. Shared-storage backup file handling as in taskerList.

MCP: [`frecency_tasker_get`](command-reference.md#frecency_tasker_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerGet.kind.project` | kind=project | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerGet.kind.profile` | kind=profile | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerGet.kind.task` | kind=task | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerGet.kind.scene` | kind=scene | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerImport

Replace the whole Tasker configuration with the supplied TaskerData XML. Destructive beyond the write prefix by design: requires the Tasker gate, the separate phone-only write gate (default off), a paired token and the explicit command.taskerImport grant (no bundle). A snapshot of the current config is always taken first and kept; dryRun=true returns the added/changed/removed diff plus the snapshot sha256, and a real import requires confirmSnapshotSha256 equal to the fresh pre-import snapshot sha, so a config that changed since review refuses. Anonymous tasks/profiles/scenes and duplicate names/ids refuse. The proxy token global is preserved across the import. persisted=false always (see taskerPut); verified by re-reading after applying.

MCP: [`frecency_tasker_import`](command-reference.md#frecency_tasker_import). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerImport` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerList

List Tasker projects/profiles/tasks/scenes (kind, id, name) and global variable names (names only, never values) via the vendored proxy on 127.0.0.1:1821. Requires the phone-only Tasker gate on and a paired proxy token; gate off refuses before any socket. Explicit command.taskerList grant only; no bundle. Each read makes Tasker write its full configuration to shared storage (/sdcard/Tasker/configs/user/tasker-mcp-live.xml); Frecency attempts to delete it after reading and reports sharedBackupFile honestly.

MCP: [`frecency_tasker_list`](command-reference.md#frecency_tasker_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerList.kind.project` | kind=project | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerList.kind.profile` | kind=profile | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerList.kind.task` | kind=task | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.taskerList.kind.scene` | kind=scene | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerPersist

Assisted Tasker persist: make Tasker save its running configuration (taskerPut/Delete/Import report persisted=false) by visibly opening the Tasker editor and Backing out of it. Requires the Tasker bridge gate, the separate phone-only write gate, the accessibility second gate with a connected accessibility service, and an unlocked interactive device; dryRun=true reports those preconditions only. Remote callers first call without confirmId to create an owner-visible phone confirmation (outcome confirmation_required), the owner approves on the phone, then the caller repeats with confirmId within 120 seconds of approval; a direct owner-UI call needs no confirmation. At most two Back presses, stopping as soon as the observed foreground leaves Tasker; an unexpected dialog aborts with blocked_by_dialog and nothing is clicked. Success is outcome persist_completed with persisted=unverified_editor_exit and verifiedBackExit=true: the editor exit is observed, Tasker's own write is not independently verified. Explicit command.taskerPersist grant only, no bundle; cannot run inside jobStart, sequence or batch.

MCP: [`frecency_tasker_persist`](command-reference.md#frecency_tasker_persist). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerPersist` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerPut

Create or replace one Tasker task/profile (entity XML, optionally wrapped in a single-entity TaskerData export) via the vendored proxy. The entity name must carry the phone-configured write-allow prefix (default MCP_; empty prefix disables writes). Requires the Tasker gate on, the separate phone-only write gate on (default off), a paired token and the explicit command.taskerPut grant (no bundle). A snapshot of the current config is kept before writing; the fresh-vs-proposed diff must touch only the target (plus project membership) or the write refuses. dryRun returns the diff without applying. Result always carries persisted=false: edits live in Tasker's running copy and vanish on Tasker restart unless saved in the Tasker editor. Tasks apply via Import Data in place by name (Tasker's own refusal surfaces as tasker_import_failed); profiles apply as a whole-config import. Verified by re-reading the config after applying; applied_unverified is reported honestly with verifyDetail naming whether readbacks showed the change, never as success.

MCP: [`frecency_tasker_put`](command-reference.md#frecency_tasker_put). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerPut` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerRun

Run any named Tasker task via Tasker's external-access broadcast (general bridge, 0.98.0: no per-task allowlist). Tasker tasks are arbitrary automation: explicit command.taskerRun grant only, no bundle, and the phone-only Tasker gate (Bridges settings or the Tasker chrome switch) must be on. Variables are bounded lowercase local variables with string/number/boolean values, sent as Tasker %name values; parameters map to %par1..%par8. Outcome is submitted, never delivered or completed: Tasker completion broadcasts are unauthenticated and are not trusted. Audit records the task name and variable names, never values.

MCP: [`frecency_tasker_run`](command-reference.md#frecency_tasker_run). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerRun` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerStatus

Tasker bridge posture, read-only: installed, package, version, run-tasks permission granted, phone-only gate enabled, externalAccess (always unknown: Tasker's Allow External Access setting cannot be read and is never probed with a real task), proxy state (not_configured/down/up/unauthorized, cached authenticated ping to 127.0.0.1:1821, project version vs the vendored asset), config-write posture (separate phone-only write gate default off, write-allow prefix, last write with persisted=false), inbound (removed in 0.98.0) and the last run outcome (task and variable names only). Callable with the gate off so the gate state itself is reportable. Explicit command.taskerStatus grant only; no bundle.

MCP: [`frecency_tasker_status`](command-reference.md#frecency_tasker_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## termuxRun

Run an argv-only command in Termux via the RUN_COMMAND intent. This is arbitrary code execution as the Termux user: explicit command.termuxRun grant only, no bundle, denied to widgets. path must be absolute under an allowlisted root (default Termux home/prefix); no shell form, no environment map, workdir under allowlisted roots. Requires the bridge enabled on the phone, the com.termux.permission.RUN_COMMAND permission granted, and Termux allow-external-apps=true. The Google Play Termux build lacks the RUN_COMMAND API entirely and fails bridge_target_unavailable before any permission check; install F-Droid/GitHub Termux for this bridge. Results return through a token-bound exactly-once PendingIntent; timeout reports outcome unknown, never success.

MCP: [`frecency_termux_run`](command-reference.md#frecency_termux_run). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.termuxRun` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.switchToNewSessionAndOpenActivity` | sessionAction=switchToNewSessionAndOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.keepCurrentSessionAndOpenActivity` | sessionAction=keepCurrentSessionAndOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.switchToNewSessionAndDontOpenActivity` | sessionAction=switchToNewSessionAndDontOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.keepCurrentSessionAndDontOpenActivity` | sessionAction=keepCurrentSessionAndDontOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## termuxStatus

Termux bridge posture: installed, version, variant (google_play/run_command/unknown_no_run_command/not_installed), runCommandApiAvailable, runCommandServicePresent, plain detail, RUN_COMMAND permission granted, bridge enabled, allowed roots, recent run registry (metadata only). The Google Play Termux build has no RUN_COMMAND API at all (nothing to grant); only F-Droid/GitHub Termux defines it. allow-external-apps is unverifiable before a run and is reported as such. Explicit command.termuxStatus grant only; no bundle.

MCP: [`frecency_termux_status`](command-reference.md#frecency_termux_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.termuxStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## themeApply

Apply a themeId from frecency_launcher_catalogue. Like the native theme picker this clears the launcher background, widget style defaults and per-widget style overrides, except overrides on locked pages and locked widgets are preserved and counted in preservedStyleOverrides. Blocked in safe mode.

MCP: [`frecency_theme_apply`](command-reference.md#frecency_theme_apply). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.themeApply` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tokenLifecycle

Token lifecycle completion. action=status lists visible tokens (owner: all; scoped: self and descendants) with expiry state, days to expiry, credential age, rotation due, last used, lineage and dormant suspension. action=pruneExpired revokes expired tokens the caller may administer (optional ids subset) and reports orphaned descendants, which become effectively disabled rather than silently deleted. Rotation itself stays remoteTokens rotate (secret shown once); expiry is enforced at authentication. Explicit per-action grants only.

MCP: [`frecency_token_lifecycle`](command-reference.md#frecency_token_lifecycle). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tokenLifecycle` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.tokenLifecycle.action.status` | action=status | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.tokenLifecycle.action.pruneExpired` | action=pruneExpired | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tsnetSet

Set embedded tsnet node enabled/hostname/tags. Sensitive and owner-only when enrolled; enabling an unenrolled node is phone-only. There is deliberately no auth-key field: enrolment happens on the phone. Status is frecency_tsnet_status (diagnostics.read).

MCP: [`frecency_tsnet_set`](command-reference.md#frecency_tsnet_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tsnetSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tsnetStatus

Embedded tsnet node status: enabled/compiledIn/supportedAbi/enrolled/running, hostname, tags, fqdn, IPs, certDomains, certReady/certError/prewarmState, handshake errors, lastError and lastStartError, runtimeState (IDLE/STARTING/RUNNING/FAILED), startupStage/failedStage/stageElapsedMs (honest observable startup stage; elapsed live while starting, frozen on exit), startAttempts (monotonic per process), logsTruncated, consecutiveStartFailures, nextRetryAtElapsedMs (elapsed-realtime retry deadline or null), retryBlocked (non-transient error latched until explicit enable/resume/heal). Optional includeLogs (default false) adds a bounded redacted log tail of at most maxLogLines (1..200, default 50) lines. The auth URL is never returned. diagnostics.read; works in safe mode. healthy requires running and certReady.

MCP: [`frecency_tsnet_status`](command-reference.md#frecency_tsnet_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tsnetStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## uiDump

Read the current semantic launcher UI tree.

MCP: [`frecency_ui_dump`](command-reference.md#frecency_ui_dump). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.uiDump` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## undoApply

Apply one undo entry. Requires confirm=true and expectedCurrentRevision (mandatory CAS: the structural revision you previewed against). The undo is itself journaled, so it can be undone. Restoring scripts/automation/unknown namespaces requires owner or config authority. Restored units stay inactive unless already pinned. Explicit command.undoApply grant only.

MCP: [`frecency_undo_apply`](command-reference.md#frecency_undo_apply). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.undoApply` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## undoList

List undo journal entries (metadata only, never documents). Non-owners see only their own entries; the owner sees all. Includes per-partition evicted counts so lost history is visible. Explicit command.undoList grant only.

MCP: [`frecency_undo_list`](command-reference.md#frecency_undo_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.undoList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## undoPreview

Preview restoring one undo entry: structural config diff from current to the pre-image, appliesCleanly/diverged, and the partial-scope notes (runtime state, provider bindings, assets and activations are not restored). Explicit command.undoPreview grant only.

MCP: [`frecency_undo_preview`](command-reference.md#frecency_undo_preview). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.undoPreview` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## usageAnalytics

Aggregate per-package usage over windowDays (default: configured frecency window): launches (derived from activity-resumed events), foregroundMinutes, lastUsedAt, activeDays, firstInstallTime, and trend versus the previous equal window (compareWindowDays defaults to windowDays). One row per package. Totals cover caller-visible packages before the unusedSinceDays filter (entryCount is the filtered count). Aggregates only: no raw usage events, and non-owner callers get day-coarsened lastUsedAt and firstInstallTime. unusedSinceDays keeps only apps not used for at least that many days (never-used included), with last-used known over max(windowDays, unusedSinceDays). Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.usageAnalytics or apps.read.v3.

MCP: [`frecency_usage_analytics`](command-reference.md#frecency_usage_analytics). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.usageAnalytics` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## verifiedAction

Execute one allowlisted inner command (launcher mutations, appAction launch/appInfo, selectPage, tap/longPress/setText/scroll, accessibilityAction, notificationManage; intent owner-only) through the full grant pipeline under your actor, then poll a postcondition (foregroundPackage, launcherPage, semanticNodePresent/Absent, accessibilityNodePresent, notificationAbsent, configRevision, deviceState, packageInstalled/Absent) until it holds or timeoutMilliseconds expires. Result state is verified, unverified (observed only through a coarse/unavailable source, never claimed as proof), timeout with last observed state, or action_failed. There is no presence/in-hand gate (removed in 0.53): input injection runs when grants, policy and the phone-only gates allow it, including while the phone is in hand. Needs explicit command.verifiedAction plus the inner command and postcondition read grants; no bundle includes it.

MCP: [`frecency_verified_action`](command-reference.md#frecency_verified_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.verifiedAction` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## waitFor

Wait up to a bounded interval for one semantic ID to appear in the launcher snapshot.

MCP: [`frecency_wait_for`](command-reference.md#frecency_wait_for). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.waitFor` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetGet

Read one widget by its stable H/V widget address. A quarantined placeholder returns only id, type quarantined, cell, redacted title and headline; mutating it fails with item_quarantined.

MCP: [`frecency_widget_get`](command-reference.md#frecency_widget_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetManage

Widget structure management by widgetAddress from frecency_home_get or frecency_widget_get. action delete: confirm true; provider widgets release their appWidgetId; the echoed title is null for a hidden placed app/provider widget without hidden authority. action patch: at least one of title, enabled, locked, style (object, or null to clear the override), size {columnSpan?, rowSpan?} (every type: resize anchored at the current cell, either span may be omitted, validated against the grid and collisions like frecency_widget_resize), options {columns?, iconSizeDp?, showLabels?} (unified icon-grid density: columns 2 to 8 or null for auto, iconSizeDp 24 to 96 or null for auto, showLabels boolean or null for the default; html stores it in state.options, suggestions/appGroup render it natively, app takes iconSizeDp/showLabels only, provider widgets reject options as they have no icon grid; size and options are reported by frecency_widget_get and frecency_home_get for every widget), component (app widgets only: retarget), displayStyle (app only: iconLabel, button, buttonIconLabel), components (appGroup only: 1 to 32 unique components in configured order), autoSort (appGroup only: true frecency+prediction member order, false configured order, null global chrome groupAutoSort default; reported by frecency_widget_get), showTitle (HTML widgets only: native title label above the widget, default false; reported by frecency_widget_get), showWhyLabels and maxCount (suggestions widgets only: why-label visibility, default true, and a 1 to 8 cap or null for span-derived Auto; both reported by frecency_widget_get). Title patch also renames provider widgets. Fields invalid for the widget type are rejected. action saveToLibrary: HTML widgets only, packageId names the template; replacing an existing package needs confirm true. A locked page or widget refuses delete and patch, except a patch whose only field is locked false. Blocked in safe mode.

MCP: [`frecency_widget_manage`](command-reference.md#frecency_widget_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.widgetManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.widgetManage.action.patch` | action=patch | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.widgetManage.action.saveToLibrary` | action=saveToLibrary | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetMove

Move one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

MCP: [`frecency_widget_move`](command-reference.md#frecency_widget_move). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetMove` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetResize

Resize one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

MCP: [`frecency_widget_resize`](command-reference.md#frecency_widget_resize). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetResize` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## Restrictions and errors

Missing grants return remote_permission_denied. Unknown/duplicate grants return validation_failed. Invalid credentials fail authentication. Token expiry, enabled state, rotation, revocation, rolling request limits and exact SMS address restrictions are separate checks; see [token administration](remote-access-tokens.md). A previously accepted effect cannot be recalled by revoking a token.

The picker searches grant IDs, titles and descriptions without dropping checked items. Common feature grants appear first; Show command permissions reveals the operation catalogue. Search also finds command grants directly. Review both the command definition and the Android access it needs before granting it.
