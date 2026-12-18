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

Grants are additive alternatives. A broad grant is not narrowed by adding a narrower one. owner must be selected alone. command.<type> allows every accepted argument of that command. Suffixes such as .action.stat and .resource.sms require those exact explicit selector values. Combined resource/action suffixes require both. Other required parameters and validation still apply. Invalid direct calls fail before Android permission prompts or effects.

Operation scopes apply across the device, not to a particular file path, package, app ID, session or SDK member unless that operation explicitly enforces such ownership. Explicit launcher UI-action grants can reach Dikciz settings; ui.control remains restricted to other apps. File writes/moves/copies into watched source or configuration can reload executable code. Code/source installation, script/app invocation, generic SDK, shell, intents, configuration changes and credential administration can confer broad owner-equivalent authority. A camera-start grant does not imply image-stream-read or file-read access. Select related result/stop commands separately. Jobs additionally require the nested command's grants and enforce caller ownership of records.

Basic device/control/authentication status, self access information and packaged documentation/tool search remain available to valid authenticated clients. These baseline tools do not grant phone mutations or owner search collections. Local owner bindings do not use a bearer token. Read-only actors independently reject mutations. Existing events.read receives the shared event feed; granting a journal command does not enable live WebSocket broadcasts.

## Named feature grants

| Grant | Name | Definition | MCP operations |
| --- | --- | --- | --- |
| `owner` | Full owner access | All operations, including shell, SDK, scripting, configuration, installation and access-token administration. | All operations |
| `sms.read` | Read SMS | Read SMS history and sender/message data through the SMS provider. | [dikciz_content_query](command-reference.md#dikciz_content_query) |
| `sms.send` | Send SMS | Send tracked SMS, read send receipts and select a SIM. Does not grant SMS history access. | [dikciz_sim_list](command-reference.md#dikciz_sim_list), [dikciz_sms_send](command-reference.md#dikciz_sms_send), [dikciz_sms_status](command-reference.md#dikciz_sms_status) |
| `sim.read` | Read SIMs and own numbers | Read SIM subscriptions and own phone numbers when Android permits. | [dikciz_sim_list](command-reference.md#dikciz_sim_list) |
| `contacts.read` | Read contacts | Read contacts, phone numbers, email addresses and contact data. | [dikciz_content_query](command-reference.md#dikciz_content_query) |
| `contacts.write` | Edit contacts | Create, change or delete contact records. Does not grant contact reads. | [dikciz_content_batch](command-reference.md#dikciz_content_batch), [dikciz_content_write](command-reference.md#dikciz_content_write) |
| `calendar.read` | Read calendars | Read calendars, agenda entries and reminders. | [dikciz_content_query](command-reference.md#dikciz_content_query) |
| `calendar.write` | Edit calendars | Create, change or delete calendar records. | [dikciz_content_batch](command-reference.md#dikciz_content_batch), [dikciz_content_write](command-reference.md#dikciz_content_write) |
| `calls.read` | Read calls | Read call history and current call state. | [dikciz_call_control](command-reference.md#dikciz_call_control), [dikciz_content_query](command-reference.md#dikciz_content_query) |
| `calls.control` | Control calls | Read state and place, answer or end calls. | [dikciz_call_control](command-reference.md#dikciz_call_control) |
| `sensors.read` | Read sensors | Read sensor inventory and bounded live samples. | [dikciz_sensor_readings](command-reference.md#dikciz_sensor_readings) |
| `screen.capture` | Capture screenshots | Read screenshots of the launcher and other visible apps. | [dikciz_display_screenshot](command-reference.md#dikciz_display_screenshot), [dikciz_screenshot](command-reference.md#dikciz_screenshot) |
| `ui.read` | Read UI components | Read visible launcher and Accessibility structures, text and semantic IDs. | [dikciz_accessibility_snapshot](command-reference.md#dikciz_accessibility_snapshot), [dikciz_find](command-reference.md#dikciz_find), [dikciz_snapshot](command-reference.md#dikciz_snapshot), [dikciz_ui_dump](command-reference.md#dikciz_ui_dump), [dikciz_wait_for](command-reference.md#dikciz_wait_for) |
| `ui.control` | Read and control other apps | Broad UI authority, including actions such as messaging inside other apps. Does not permit changing Frecency itself. | [dikciz_accessibility_action](command-reference.md#dikciz_accessibility_action), [dikciz_accessibility_snapshot](command-reference.md#dikciz_accessibility_snapshot), [dikciz_find](command-reference.md#dikciz_find), [dikciz_snapshot](command-reference.md#dikciz_snapshot), [dikciz_ui_dump](command-reference.md#dikciz_ui_dump), [dikciz_wait_for](command-reference.md#dikciz_wait_for) |
| `apps.read` | Read installed apps | Read launchable apps, icons and package metadata. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_app_icon](command-reference.md#dikciz_app_icon), [dikciz_package_info](command-reference.md#dikciz_package_info) |
| `apps.launch` | Open apps | Read app metadata, open apps and show their Android app-info screen. | [dikciz_app_action](command-reference.md#dikciz_app_action), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_app_icon](command-reference.md#dikciz_app_icon), [dikciz_launch_app](command-reference.md#dikciz_launch_app), [dikciz_package_info](command-reference.md#dikciz_package_info) |
| `device.read` | Read device measurements | Read battery, memory/storage, audio and camera inventories and device state. | [dikciz_audio_devices](command-reference.md#dikciz_audio_devices), [dikciz_camera_capabilities](command-reference.md#dikciz_camera_capabilities), [dikciz_camera_list](command-reference.md#dikciz_camera_list), [dikciz_device_state](command-reference.md#dikciz_device_state) |
| `device.control` | Control device settings | Control torch, vibration, brightness, rotation and screen timeout. | [dikciz_system_setting](command-reference.md#dikciz_system_setting), [dikciz_torch_control](command-reference.md#dikciz_torch_control), [dikciz_vibration_control](command-reference.md#dikciz_vibration_control) |
| `location.read` | Read location | Read permitted fixes, geocoding and satellite observations. | [dikciz_geocode](command-reference.md#dikciz_geocode), [dikciz_gnss_status](command-reference.md#dikciz_gnss_status), [dikciz_location_get](command-reference.md#dikciz_location_get) |
| `notifications.read` | Read notifications | Read notification contents and action metadata. | [dikciz_notifications_list](command-reference.md#dikciz_notifications_list) |
| `notifications.control` | Act on notifications | Read notifications, dismiss, snooze and send inline replies, which can send messages. | [dikciz_notification_manage](command-reference.md#dikciz_notification_manage), [dikciz_notifications_list](command-reference.md#dikciz_notifications_list) |
| `media.read` | Read media | Read media provider metadata and active media sessions. | [dikciz_content_query](command-reference.md#dikciz_content_query), [dikciz_media_sessions_list](command-reference.md#dikciz_media_sessions_list) |
| `files.read` | Read files | Read and search all files Frecency can access, excluding protected credentials. | [dikciz_file_list](command-reference.md#dikciz_file_list), [dikciz_file_manage](command-reference.md#dikciz_file_manage), [dikciz_file_read](command-reference.md#dikciz_file_read) |
| `logs.read` | Read script logs | Read the sanitized script-log snapshot, which may contain script data. | [dikciz_script_logs](command-reference.md#dikciz_script_logs) |
| `events.read` | Read legacy automation events | Read dispatched event history and live launcher broadcasts from the legacy grant epoch, including payloads from every permitted Android source. Does not include T2 change-feed types (configChanged, appLaunched, agentCardPosted, agentCardAction) live or in the journal; those need events.read.v2. Holding both epochs reads the full journal. | [dikciz_event_journal_read](command-reference.md#dikciz_event_journal_read), [dikciz_event_journal_status](command-reference.md#dikciz_event_journal_status) |
| `search.read` | Read owner search collections | Read explicitly indexed owner text in every custom search collection. | [dikciz_search_query](command-reference.md#dikciz_search_query), [dikciz_search_read](command-reference.md#dikciz_search_read) |
| `search.write` | Edit owner search collections | Upsert, remove or clear custom indexes. Built-in documentation and tools remain protected. | [dikciz_search_index](command-reference.md#dikciz_search_index) |
| `speech.output` | Speak text | Speak text, list TTS voices and stop speech output. | [dikciz_speech_speak](command-reference.md#dikciz_speech_speak), [dikciz_speech_stop](command-reference.md#dikciz_speech_stop), [dikciz_speech_voices](command-reference.md#dikciz_speech_voices) |
| `bluetooth.read` | Read Bluetooth devices | Read paired devices and perform bounded nearby-device scans. | [dikciz_bluetooth_devices](command-reference.md#dikciz_bluetooth_devices), [dikciz_bluetooth_scan](command-reference.md#dikciz_bluetooth_scan) |
| `wifi.read` | Read Wi-Fi networks | Read cached Wi-Fi networks and request a bounded fresh scan. | [dikciz_wifi_scan](command-reference.md#dikciz_wifi_scan), [dikciz_wifi_scan_results](command-reference.md#dikciz_wifi_scan_results) |
| `usb.read` | Read USB inventory | Read attached USB device and interface metadata. | [dikciz_usb_devices](command-reference.md#dikciz_usb_devices) |
| `nfc.read` | Read NFC tags | Read NFC status and bounded presented-tag data. No writes or raw transactions. | [dikciz_nfc_read](command-reference.md#dikciz_nfc_read), [dikciz_nfc_status](command-reference.md#dikciz_nfc_status) |
| `launcher.read` | Read launcher structure | Read the page map, individual widgets, the launcher catalogue (widget packages, themes, fonts, wallpapers), the Android provider-widget catalogue and the app catalogue, and dry-run validate a configuration document. Does not read the full configuration document, screenshots or the semantic UI tree. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_widget_get](command-reference.md#dikciz_widget_get) |
| `launcher.edit` | Edit launcher structure | Everything launcher.read permits, plus page management (create, delete, rename, move, lock, set home), widget management (delete, patch, save HTML widgets to the library), adding/moving/resizing widgets, grid changes, page selection, theme application and provider-widget add/reconfigure. Provider add may ask the phone owner to approve binding or configuration. Does not permit configuration replace/seed/reset, tap or other UI injection, shell, app uninstall or other app actions, restart or safe-mode entry; those need their own explicit grants. | [dikciz_add_widget](command-reference.md#dikciz_add_widget), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_grid_set](command-reference.md#dikciz_grid_set), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_page_manage](command-reference.md#dikciz_page_manage), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_provider_manage](command-reference.md#dikciz_provider_manage), [dikciz_select_page](command-reference.md#dikciz_select_page), [dikciz_theme_apply](command-reference.md#dikciz_theme_apply), [dikciz_widget_get](command-reference.md#dikciz_widget_get), [dikciz_widget_manage](command-reference.md#dikciz_widget_manage), [dikciz_widget_move](command-reference.md#dikciz_widget_move), [dikciz_widget_resize](command-reference.md#dikciz_widget_resize) |
| `launcher.read.v2` | Read launcher structure and chrome | Everything launcher.read permits, plus reading the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with dikciz_chrome_get. The chrome read returns configuration only, never the dock app list or usage data. launcher.read itself is unchanged and does not include the chrome read. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_widget_get](command-reference.md#dikciz_widget_get) |
| `launcher.edit.v2` | Edit launcher structure and chrome | Everything launcher.edit permits, plus reading and setting the native chrome configuration (dock mode and count, page-indicator mode, chrome shortcuts) with dikciz_chrome_get and dikciz_chrome_set. launcher.edit itself is unchanged and does not include chrome access; those need this bundle or the explicit command.chromeGet and command.chromeSet grants. | [dikciz_add_widget](command-reference.md#dikciz_add_widget), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_chrome_set](command-reference.md#dikciz_chrome_set), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_grid_set](command-reference.md#dikciz_grid_set), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_page_manage](command-reference.md#dikciz_page_manage), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_provider_manage](command-reference.md#dikciz_provider_manage), [dikciz_select_page](command-reference.md#dikciz_select_page), [dikciz_theme_apply](command-reference.md#dikciz_theme_apply), [dikciz_widget_get](command-reference.md#dikciz_widget_get), [dikciz_widget_manage](command-reference.md#dikciz_widget_manage), [dikciz_widget_move](command-reference.md#dikciz_widget_move), [dikciz_widget_resize](command-reference.md#dikciz_widget_resize) |
| `launcher.edit.v3` | Edit launcher structure with atomic layout batches | Everything launcher.edit.v2 permits, plus atomic layout batches with dikciz_layout_apply (mandatory revision CAS, dry-run diff, undo journal). Each batch operation is re-checked against its own command grant at execution, so this bundle is the documented superset that makes batches usable. launcher.edit and launcher.edit.v2 are unchanged and do not include layout batches. | [dikciz_add_widget](command-reference.md#dikciz_add_widget), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_chrome_set](command-reference.md#dikciz_chrome_set), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_grid_set](command-reference.md#dikciz_grid_set), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_layout_apply](command-reference.md#dikciz_layout_apply), [dikciz_page_manage](command-reference.md#dikciz_page_manage), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_provider_manage](command-reference.md#dikciz_provider_manage), [dikciz_select_page](command-reference.md#dikciz_select_page), [dikciz_theme_apply](command-reference.md#dikciz_theme_apply), [dikciz_widget_get](command-reference.md#dikciz_widget_get), [dikciz_widget_manage](command-reference.md#dikciz_widget_manage), [dikciz_widget_move](command-reference.md#dikciz_widget_move), [dikciz_widget_resize](command-reference.md#dikciz_widget_resize) |
| `apps.read.v2` | Read installed apps and intent catalogue | Everything apps.read permits, plus the read-only intent catalogue of exported activities, deep links and shortcuts with dikciz_intent_catalogue. The catalogue is discovery data only; launching arbitrary exported activities is not granted. apps.read itself is unchanged. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_app_icon](command-reference.md#dikciz_app_icon), [dikciz_intent_catalogue](command-reference.md#dikciz_intent_catalogue), [dikciz_package_info](command-reference.md#dikciz_package_info) |
| `events.read.v2` | Read the change feed | Read the durable change feed through named consumers: journal status, journal read, consumer read, ack, list and forget, restricted to journal-always metadata event types (configChanged, packageChanged, appLaunched, agentCardPosted, agentCardAction). Payloads carry revisions, counts, package names and card ids only, never config or card content. events.read is the legacy epoch and never receives the new feed types; holding both epochs reads the full journal. Consumers are actor-namespaced. | [dikciz_event_consumer_ack](command-reference.md#dikciz_event_consumer_ack), [dikciz_event_consumer_forget](command-reference.md#dikciz_event_consumer_forget), [dikciz_event_consumer_read](command-reference.md#dikciz_event_consumer_read), [dikciz_event_consumers_list](command-reference.md#dikciz_event_consumers_list), [dikciz_event_journal_read](command-reference.md#dikciz_event_journal_read), [dikciz_event_journal_status](command-reference.md#dikciz_event_journal_status) |
| `agentCards.post` | Post proactive agent cards | Post, list and manage your own structured home cards with dikciz_agent_card_post, dikciz_agent_cards_list and dikciz_agent_card_manage. Cards are bounded plain-text data with allowlisted actions, subject to owner quiet-hours, priority, expiry and anti-spam policy. Other actors cards and the card policy are not included. | [dikciz_agent_card_manage](command-reference.md#dikciz_agent_card_manage), [dikciz_agent_card_post](command-reference.md#dikciz_agent_card_post), [dikciz_agent_cards_list](command-reference.md#dikciz_agent_cards_list) |
| `launcher.read.v3` | Read launcher structure, chrome and frecency config | Everything launcher.read.v2 permits, plus reading the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with dikciz_frecency_get. Hidden-app existence is sensitive: launcher.read and launcher.read.v2 do not include it. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_frecency_get](command-reference.md#dikciz_frecency_get), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_widget_get](command-reference.md#dikciz_widget_get) |
| `launcher.edit.v4` | Edit launcher structure, chrome, layout batches and frecency | Everything launcher.edit.v3 permits, plus reading and updating the frecency configuration (weights, half-life, window, pins, boosts, exclusions and the hidden-app list) with dikciz_frecency_get and dikciz_frecency_update. launcher.edit, launcher.edit.v2 and launcher.edit.v3 are unchanged and do not include frecency access. | [dikciz_add_widget](command-reference.md#dikciz_add_widget), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_chrome_set](command-reference.md#dikciz_chrome_set), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_frecency_get](command-reference.md#dikciz_frecency_get), [dikciz_frecency_update](command-reference.md#dikciz_frecency_update), [dikciz_grid_set](command-reference.md#dikciz_grid_set), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_layout_apply](command-reference.md#dikciz_layout_apply), [dikciz_page_manage](command-reference.md#dikciz_page_manage), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_provider_manage](command-reference.md#dikciz_provider_manage), [dikciz_select_page](command-reference.md#dikciz_select_page), [dikciz_theme_apply](command-reference.md#dikciz_theme_apply), [dikciz_widget_get](command-reference.md#dikciz_widget_get), [dikciz_widget_manage](command-reference.md#dikciz_widget_manage), [dikciz_widget_move](command-reference.md#dikciz_widget_move), [dikciz_widget_resize](command-reference.md#dikciz_widget_resize) |
| `apps.read.v3` | Read installed apps, intent catalogue, frecency explain and usage analytics | Everything apps.read.v2 permits, plus per-app frecency score breakdowns with dikciz_frecency_explain, aggregate usage analytics with dikciz_usage_analytics, app catalogue sort=frecency, and catalogue/explain/analytics includeHidden. Usage-derived behaviour data and hidden-app existence are sensitive: apps.read and apps.read.v2 do not include them. Analytics are aggregates only; no raw usage events are returned. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_app_icon](command-reference.md#dikciz_app_icon), [dikciz_frecency_explain](command-reference.md#dikciz_frecency_explain), [dikciz_intent_catalogue](command-reference.md#dikciz_intent_catalogue), [dikciz_package_info](command-reference.md#dikciz_package_info), [dikciz_usage_analytics](command-reference.md#dikciz_usage_analytics) |
| `launcher.read.v4` | Read launcher structure, chrome, frecency, gestures, search providers, profiles and context modes | Everything launcher.read.v3 permits, plus reading gesture mappings, the search provider registry (provider kinds, order, privacy classes and custom action titles; file roots and the web template are redacted for bundle holders), layout profiles and context modes (trigger kinds only; SSID and location values are redacted for bundle holders). Search query/execute are not included. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_context_modes_get](command-reference.md#dikciz_context_modes_get), [dikciz_frecency_get](command-reference.md#dikciz_frecency_get), [dikciz_gestures_get](command-reference.md#dikciz_gestures_get), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_profiles_list](command-reference.md#dikciz_profiles_list), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_search_providers_get](command-reference.md#dikciz_search_providers_get), [dikciz_widget_get](command-reference.md#dikciz_widget_get) |
| `launcher.edit.v5` | Edit launcher structure, gestures, search providers, profiles and context modes | Everything launcher.edit.v4 permits, plus reading and updating gesture mappings, the search provider registry, layout profiles (including switching) and context modes (including manual activation). This bundle does not reach DND or search execution: pinning a mode DND portion, authoring a toggleDnd gesture and applying a mode DND portion additionally need explicit command.dndSet, and writing custom search actions, file roots or the web template additionally needs explicit command.searchProvidersUpdate plus command.searchProviderExecute. DND set and search query/execute are not included. launcher.edit through launcher.edit.v4 are unchanged. | [dikciz_add_widget](command-reference.md#dikciz_add_widget), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_chrome_set](command-reference.md#dikciz_chrome_set), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_context_mode_activate](command-reference.md#dikciz_context_mode_activate), [dikciz_context_modes_get](command-reference.md#dikciz_context_modes_get), [dikciz_context_modes_update](command-reference.md#dikciz_context_modes_update), [dikciz_frecency_get](command-reference.md#dikciz_frecency_get), [dikciz_frecency_update](command-reference.md#dikciz_frecency_update), [dikciz_gestures_get](command-reference.md#dikciz_gestures_get), [dikciz_gestures_update](command-reference.md#dikciz_gestures_update), [dikciz_grid_set](command-reference.md#dikciz_grid_set), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_layout_apply](command-reference.md#dikciz_layout_apply), [dikciz_page_manage](command-reference.md#dikciz_page_manage), [dikciz_profile_switch](command-reference.md#dikciz_profile_switch), [dikciz_profiles_list](command-reference.md#dikciz_profiles_list), [dikciz_profiles_update](command-reference.md#dikciz_profiles_update), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_provider_manage](command-reference.md#dikciz_provider_manage), [dikciz_search_providers_get](command-reference.md#dikciz_search_providers_get), [dikciz_search_providers_update](command-reference.md#dikciz_search_providers_update), [dikciz_select_page](command-reference.md#dikciz_select_page), [dikciz_theme_apply](command-reference.md#dikciz_theme_apply), [dikciz_widget_get](command-reference.md#dikciz_widget_get), [dikciz_widget_manage](command-reference.md#dikciz_widget_manage), [dikciz_widget_move](command-reference.md#dikciz_widget_move), [dikciz_widget_resize](command-reference.md#dikciz_widget_resize) |
| `device.read.v2` | Read device measurements and Do Not Disturb state | Everything device.read permits, plus reading the Do Not Disturb interruption filter and whether notification-policy access is granted, with dikciz_dnd_get. Setting DND is not included; it needs the explicit command.dndSet grant and owner-granted notification-policy access. | [dikciz_audio_devices](command-reference.md#dikciz_audio_devices), [dikciz_camera_capabilities](command-reference.md#dikciz_camera_capabilities), [dikciz_camera_list](command-reference.md#dikciz_camera_list), [dikciz_device_state](command-reference.md#dikciz_device_state), [dikciz_dnd_get](command-reference.md#dikciz_dnd_get) |
| `events.read.v3` | Read the change feed including profile and context-mode changes | Everything events.read.v2 permits, plus profileChanged and contextModeChanged journal-always metadata (profile/mode ids, actor and reason only; never trigger values or mode composition). events.read and events.read.v2 never receive the T4 types; holding legacy plus v2 plus v3 reads the full journal. | [dikciz_event_consumer_ack](command-reference.md#dikciz_event_consumer_ack), [dikciz_event_consumer_forget](command-reference.md#dikciz_event_consumer_forget), [dikciz_event_consumer_read](command-reference.md#dikciz_event_consumer_read), [dikciz_event_consumers_list](command-reference.md#dikciz_event_consumers_list), [dikciz_event_journal_read](command-reference.md#dikciz_event_journal_read), [dikciz_event_journal_status](command-reference.md#dikciz_event_journal_status) |
| `apps.read.v4` | Read installed apps, intent catalogue, frecency, roles and app shortcuts | Everything apps.read.v3 permits, plus role holder state with dikciz_roles_list and the launcher shortcut catalogue with dikciz_app_shortcuts (shortcut-host permission required; hidden apps excluded without hidden authority). Shortcut labels are app-supplied text. Launching or pinning shortcuts is not included. apps.read through apps.read.v3 are unchanged. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_app_icon](command-reference.md#dikciz_app_icon), [dikciz_app_shortcuts](command-reference.md#dikciz_app_shortcuts), [dikciz_frecency_explain](command-reference.md#dikciz_frecency_explain), [dikciz_intent_catalogue](command-reference.md#dikciz_intent_catalogue), [dikciz_package_info](command-reference.md#dikciz_package_info), [dikciz_roles_list](command-reference.md#dikciz_roles_list), [dikciz_usage_analytics](command-reference.md#dikciz_usage_analytics) |
| `apps.launch.v2` | Open apps and launch app shortcuts | Everything apps.launch permits, plus launching one app shortcut with dikciz_shortcut_launch (shortcut-host permission required, hidden authority re-checked). Pinning shortcuts and requesting roles are not included. apps.launch itself is unchanged. | [dikciz_app_action](command-reference.md#dikciz_app_action), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_app_icon](command-reference.md#dikciz_app_icon), [dikciz_launch_app](command-reference.md#dikciz_launch_app), [dikciz_package_info](command-reference.md#dikciz_package_info), [dikciz_shortcut_launch](command-reference.md#dikciz_shortcut_launch) |
| `privileged.read` | Read privileged bridge status and enrolled state | Read Shizuku bridge status (including server uid/mode) and enrolled-target state (package enabled state, permission grants, app-op modes, role holders, allowlisted setting values) through the allowlisted Shizuku facade. Reads are enrolment-gated per target and the bridge must be owner-enabled on the phone. No privileged write is included; writes need explicit per-operation command.privileged* selector grants, target enrolment, caps and, for destructive operations, per-call phone confirmation. | [dikciz_privileged_state](command-reference.md#dikciz_privileged_state), [dikciz_shizuku_status](command-reference.md#dikciz_shizuku_status) |
| `files.read.v2` | Read indexed file metadata | Read file-index status and search the metadata-only file index with dikciz_search_query/dikciz_search_read collection=files (name, path, size, modified time; never contents). Roots are owner-enrolled on the phone. Owner search collections, raw file reads and index rebuild are not included; files.read and search.read are unchanged and do not include the index. | [dikciz_file_index_status](command-reference.md#dikciz_file_index_status) |
| `sensors.read.v2` | Read sensors and sensor triggers | Everything sensors.read permits, plus sensor-trigger definitions, availability and last coarsened state with dikciz_sensor_trigger_status, and authoring visual rules on the sensorTrigger event. Trigger definitions themselves are owner-authored. sensors.read is unchanged. | [dikciz_sensor_readings](command-reference.md#dikciz_sensor_readings), [dikciz_sensor_trigger_status](command-reference.md#dikciz_sensor_trigger_status) |
| `playbooks.read` | Read playbooks and app state machines | List, read and validate playbook and per-app state machine definitions and read derived machine status. Definitions are executable configuration: reading them does not run, author or activate anything. Running, advancing, rollback, authoring and run records need explicit command.playbook*/command.appStateMachine* grants plus every inner action grant; activation is owner-only. No existing bundle gains playbook access. | [dikciz_app_state_machine_read](command-reference.md#dikciz_app_state_machine_read), [dikciz_app_state_machine_status](command-reference.md#dikciz_app_state_machine_status), [dikciz_app_state_machine_validate](command-reference.md#dikciz_app_state_machine_validate), [dikciz_app_state_machines_list](command-reference.md#dikciz_app_state_machines_list), [dikciz_playbook_read](command-reference.md#dikciz_playbook_read), [dikciz_playbook_validate](command-reference.md#dikciz_playbook_validate), [dikciz_playbooks_list](command-reference.md#dikciz_playbooks_list) |
| `lifecycle.read` | Read lifecycle health and sync state | Read listener/watchdog health, update-check record, backup schedule state, watched package versions and config sync relationship with dikciz_lifecycle_status, dikciz_packages_watch and dikciz_config_sync_status. Target paths, URLs and credentials are never returned to bundle holders. Update check, NAS backup, sync publish/apply, listener heal and token lifecycle need explicit command grants; lifecycle administration is owner-only. No existing bundle gains lifecycle access. | [dikciz_config_sync_status](command-reference.md#dikciz_config_sync_status), [dikciz_lifecycle_status](command-reference.md#dikciz_lifecycle_status), [dikciz_packages_watch](command-reference.md#dikciz_packages_watch) |
| `launcher.read.v5` | Read launcher structure and settings | Everything launcher.read.v4 permits, plus logging, limits, appearance (widgetDefault/background scopes) and control-ports reads. Appearance scope=themeFile is explicit-grant only and never bundle authority. launcher.read.v4 and earlier are unchanged. | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_appearance_get](command-reference.md#dikciz_appearance_get), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_context_modes_get](command-reference.md#dikciz_context_modes_get), [dikciz_control_ports_get](command-reference.md#dikciz_control_ports_get), [dikciz_frecency_get](command-reference.md#dikciz_frecency_get), [dikciz_gestures_get](command-reference.md#dikciz_gestures_get), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_limits_get](command-reference.md#dikciz_limits_get), [dikciz_logging_get](command-reference.md#dikciz_logging_get), [dikciz_profiles_list](command-reference.md#dikciz_profiles_list), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_search_providers_get](command-reference.md#dikciz_search_providers_get), [dikciz_widget_get](command-reference.md#dikciz_widget_get) |
| `launcher.edit.v6` | Edit launcher structure and settings | Everything launcher.edit.v5 permits, plus the launcher.read.v5 settings reads and logging/appearance (widgetDefault/background) writes with hard caps. Limits set, script management, control-ports set, tsnet set and theme-file write are not included. launcher.edit.v5 and earlier are unchanged. | [dikciz_add_widget](command-reference.md#dikciz_add_widget), [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue), [dikciz_appearance_get](command-reference.md#dikciz_appearance_get), [dikciz_appearance_set](command-reference.md#dikciz_appearance_set), [dikciz_chrome_get](command-reference.md#dikciz_chrome_get), [dikciz_chrome_set](command-reference.md#dikciz_chrome_set), [dikciz_config_validate](command-reference.md#dikciz_config_validate), [dikciz_context_mode_activate](command-reference.md#dikciz_context_mode_activate), [dikciz_context_modes_get](command-reference.md#dikciz_context_modes_get), [dikciz_context_modes_update](command-reference.md#dikciz_context_modes_update), [dikciz_control_ports_get](command-reference.md#dikciz_control_ports_get), [dikciz_frecency_get](command-reference.md#dikciz_frecency_get), [dikciz_frecency_update](command-reference.md#dikciz_frecency_update), [dikciz_gestures_get](command-reference.md#dikciz_gestures_get), [dikciz_gestures_update](command-reference.md#dikciz_gestures_update), [dikciz_grid_set](command-reference.md#dikciz_grid_set), [dikciz_home_get](command-reference.md#dikciz_home_get), [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue), [dikciz_layout_apply](command-reference.md#dikciz_layout_apply), [dikciz_limits_get](command-reference.md#dikciz_limits_get), [dikciz_logging_get](command-reference.md#dikciz_logging_get), [dikciz_logging_set](command-reference.md#dikciz_logging_set), [dikciz_page_manage](command-reference.md#dikciz_page_manage), [dikciz_profile_switch](command-reference.md#dikciz_profile_switch), [dikciz_profiles_list](command-reference.md#dikciz_profiles_list), [dikciz_profiles_update](command-reference.md#dikciz_profiles_update), [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue), [dikciz_provider_manage](command-reference.md#dikciz_provider_manage), [dikciz_search_providers_get](command-reference.md#dikciz_search_providers_get), [dikciz_search_providers_update](command-reference.md#dikciz_search_providers_update), [dikciz_select_page](command-reference.md#dikciz_select_page), [dikciz_theme_apply](command-reference.md#dikciz_theme_apply), [dikciz_widget_get](command-reference.md#dikciz_widget_get), [dikciz_widget_manage](command-reference.md#dikciz_widget_manage), [dikciz_widget_move](command-reference.md#dikciz_widget_move), [dikciz_widget_resize](command-reference.md#dikciz_widget_resize) |
| `diagnostics.read` | Read diagnostics | Redacted launcher log tail, crash logs, tsnet status (never the auth URL), listener status and the diagnostics bundle. Existing logs.read/lifecycle.read holders gain nothing. | [dikciz_crash_logs](command-reference.md#dikciz_crash_logs), [dikciz_diagnostics_bundle](command-reference.md#dikciz_diagnostics_bundle), [dikciz_launcher_logs_tail](command-reference.md#dikciz_launcher_logs_tail), [dikciz_listener_status](command-reference.md#dikciz_listener_status), [dikciz_tsnet_status](command-reference.md#dikciz_tsnet_status) |
| `launcher.safeMode` | Restart into safe mode | Restart Frecency into safe mode only (restart with safeMode true). Does not permit a plain restart, leaving safe mode, or any other operation; a plain restart needs the explicit command.restart grant. | [dikciz_restart](command-reference.md#dikciz_restart) |

## Operation index

| Ordinary command | MCP tool and parameters |
| --- | --- |
| [accessibilityAction](#accessibilityaction) | [dikciz_accessibility_action](command-reference.md#dikciz_accessibility_action) |
| [accessibilityGesture](#accessibilitygesture) | [dikciz_accessibility_gesture](command-reference.md#dikciz_accessibility_gesture) |
| [accessibilityGlobalAction](#accessibilityglobalaction) | [dikciz_accessibility_global_action](command-reference.md#dikciz_accessibility_global_action) |
| [accessibilitySnapshot](#accessibilitysnapshot) | [dikciz_accessibility_snapshot](command-reference.md#dikciz_accessibility_snapshot) |
| [activityCancel](#activitycancel) | [dikciz_activity_cancel](command-reference.md#dikciz_activity_cancel) |
| [activityConfigure](#activityconfigure) | [dikciz_activity_configure](command-reference.md#dikciz_activity_configure) |
| [activityRead](#activityread) | [dikciz_activity_read](command-reference.md#dikciz_activity_read) |
| [addWidget](#addwidget) | [dikciz_add_widget](command-reference.md#dikciz_add_widget) |
| [agentCardManage](#agentcardmanage) | [dikciz_agent_card_manage](command-reference.md#dikciz_agent_card_manage) |
| [agentCardPost](#agentcardpost) | [dikciz_agent_card_post](command-reference.md#dikciz_agent_card_post) |
| [agentCardsList](#agentcardslist) | [dikciz_agent_cards_list](command-reference.md#dikciz_agent_cards_list) |
| [agentCardsPolicy](#agentcardspolicy) | [dikciz_agent_cards_policy](command-reference.md#dikciz_agent_cards_policy) |
| [androidApiCallback](#androidapicallback) | [dikciz_android_api_callback](command-reference.md#dikciz_android_api_callback) |
| [androidApiDiscover](#androidapidiscover) | [dikciz_android_api_discover](command-reference.md#dikciz_android_api_discover) |
| [androidApiInvoke](#androidapiinvoke) | [dikciz_android_api_invoke](command-reference.md#dikciz_android_api_invoke) |
| [androidApiObjects](#androidapiobjects) | [dikciz_android_api_objects](command-reference.md#dikciz_android_api_objects) |
| [androidApiRead](#androidapiread) | [dikciz_android_api_read](command-reference.md#dikciz_android_api_read) |
| [androidApiRelease](#androidapirelease) | [dikciz_android_api_release](command-reference.md#dikciz_android_api_release) |
| [apkInstall](#apkinstall) | [dikciz_apk_install](command-reference.md#dikciz_apk_install) |
| [apkInstallCancel](#apkinstallcancel) | [dikciz_apk_install_cancel](command-reference.md#dikciz_apk_install_cancel) |
| [apkInstallSet](#apkinstallset) | [dikciz_apk_install_set](command-reference.md#dikciz_apk_install_set) |
| [apkInstallStatus](#apkinstallstatus) | [dikciz_apk_install_status](command-reference.md#dikciz_apk_install_status) |
| [appAction](#appaction) | [dikciz_app_action](command-reference.md#dikciz_app_action) |
| [appCatalogue](#appcatalogue) | [dikciz_app_catalogue](command-reference.md#dikciz_app_catalogue) |
| [appIcon](#appicon) | [dikciz_app_icon](command-reference.md#dikciz_app_icon) |
| [appShortcuts](#appshortcuts) | [dikciz_app_shortcuts](command-reference.md#dikciz_app_shortcuts) |
| [appStateMachineActivate](#appstatemachineactivate) | [dikciz_app_state_machine_activate](command-reference.md#dikciz_app_state_machine_activate) |
| [appStateMachineAdvance](#appstatemachineadvance) | [dikciz_app_state_machine_advance](command-reference.md#dikciz_app_state_machine_advance) |
| [appStateMachineDelete](#appstatemachinedelete) | [dikciz_app_state_machine_delete](command-reference.md#dikciz_app_state_machine_delete) |
| [appStateMachineRead](#appstatemachineread) | [dikciz_app_state_machine_read](command-reference.md#dikciz_app_state_machine_read) |
| [appStateMachineSave](#appstatemachinesave) | [dikciz_app_state_machine_save](command-reference.md#dikciz_app_state_machine_save) |
| [appStateMachineStatus](#appstatemachinestatus) | [dikciz_app_state_machine_status](command-reference.md#dikciz_app_state_machine_status) |
| [appStateMachineValidate](#appstatemachinevalidate) | [dikciz_app_state_machine_validate](command-reference.md#dikciz_app_state_machine_validate) |
| [appStateMachinesList](#appstatemachineslist) | [dikciz_app_state_machines_list](command-reference.md#dikciz_app_state_machines_list) |
| [appearanceGet](#appearanceget) | [dikciz_appearance_get](command-reference.md#dikciz_appearance_get) |
| [appearanceSet](#appearanceset) | [dikciz_appearance_set](command-reference.md#dikciz_appearance_set) |
| [assistantLibrary](#assistantlibrary) | [dikciz_assistant_library](command-reference.md#dikciz_assistant_library) |
| [assistantLibraryManage](#assistantlibrarymanage) | [dikciz_assistant_library_manage](command-reference.md#dikciz_assistant_library_manage) |
| [assistantLibraryValidate](#assistantlibraryvalidate) | [dikciz_assistant_library_validate](command-reference.md#dikciz_assistant_library_validate) |
| [audioDevices](#audiodevices) | [dikciz_audio_devices](command-reference.md#dikciz_audio_devices) |
| [audioPlayback](#audioplayback) | [dikciz_audio_playback](command-reference.md#dikciz_audio_playback) |
| [automationDispatch](#automationdispatch) | [dikciz_automation_dispatch](command-reference.md#dikciz_automation_dispatch) |
| [automationHistory](#automationhistory) | [dikciz_automation_history](command-reference.md#dikciz_automation_history) |
| [automationHistoryEvent](#automationhistoryevent) | [dikciz_automation_history_event](command-reference.md#dikciz_automation_history_event) |
| [automationRuleDelete](#automationruledelete) | [dikciz_automation_rule_delete](command-reference.md#dikciz_automation_rule_delete) |
| [automationRulePreview](#automationrulepreview) | [dikciz_automation_rule_preview](command-reference.md#dikciz_automation_rule_preview) |
| [automationRuleSave](#automationrulesave) | [dikciz_automation_rule_save](command-reference.md#dikciz_automation_rule_save) |
| [automationRulesList](#automationruleslist) | [dikciz_automation_rules_list](command-reference.md#dikciz_automation_rules_list) |
| [automationServiceSync](#automationservicesync) | [dikciz_automation_service_sync](command-reference.md#dikciz_automation_service_sync) |
| [automationSimulate](#automationsimulate) | [dikciz_automation_simulate](command-reference.md#dikciz_automation_simulate) |
| [automationStatus](#automationstatus) | [dikciz_automation_status](command-reference.md#dikciz_automation_status) |
| [automationTrigger](#automationtrigger) | [dikciz_automation_trigger](command-reference.md#dikciz_automation_trigger) |
| [backupCreate](#backupcreate) | [dikciz_backup_create](command-reference.md#dikciz_backup_create) |
| [backupPreview](#backuppreview) | [dikciz_backup_preview](command-reference.md#dikciz_backup_preview) |
| [backupRestore](#backuprestore) | [dikciz_backup_restore](command-reference.md#dikciz_backup_restore) |
| [backupsList](#backupslist) | [dikciz_backups_list](command-reference.md#dikciz_backups_list) |
| [bluetoothDevices](#bluetoothdevices) | [dikciz_bluetooth_devices](command-reference.md#dikciz_bluetooth_devices) |
| [bluetoothExchange](#bluetoothexchange) | [dikciz_bluetooth_exchange](command-reference.md#dikciz_bluetooth_exchange) |
| [bluetoothGatt](#bluetoothgatt) | [dikciz_bluetooth_gatt](command-reference.md#dikciz_bluetooth_gatt) |
| [bluetoothPair](#bluetoothpair) | [dikciz_bluetooth_pair](command-reference.md#dikciz_bluetooth_pair) |
| [bluetoothScan](#bluetoothscan) | [dikciz_bluetooth_scan](command-reference.md#dikciz_bluetooth_scan) |
| [bridgesGet](#bridgesget) | [dikciz_bridges_get](command-reference.md#dikciz_bridges_get) |
| [bridgesUpdate](#bridgesupdate) | [dikciz_bridges_update](command-reference.md#dikciz_bridges_update) |
| [callAudio](#callaudio) | [dikciz_call_audio](command-reference.md#dikciz_call_audio) |
| [callControl](#callcontrol) | [dikciz_call_control](command-reference.md#dikciz_call_control) |
| [cameraCapabilities](#cameracapabilities) | [dikciz_camera_capabilities](command-reference.md#dikciz_camera_capabilities) |
| [cameraCapture](#cameracapture) | [dikciz_camera_capture](command-reference.md#dikciz_camera_capture) |
| [cameraList](#cameralist) | [dikciz_camera_list](command-reference.md#dikciz_camera_list) |
| [cameraVideoRecord](#cameravideorecord) | [dikciz_camera_video_record](command-reference.md#dikciz_camera_video_record) |
| [capabilities](#capabilities) | [dikciz_capabilities](command-reference.md#dikciz_capabilities) |
| [chromeGet](#chromeget) | [dikciz_chrome_get](command-reference.md#dikciz_chrome_get) |
| [chromeSet](#chromeset) | [dikciz_chrome_set](command-reference.md#dikciz_chrome_set) |
| [clipboardGet](#clipboardget) | [dikciz_clipboard_get](command-reference.md#dikciz_clipboard_get) |
| [clipboardSet](#clipboardset) | [dikciz_clipboard_set](command-reference.md#dikciz_clipboard_set) |
| [configDiff](#configdiff) | [dikciz_config_diff](command-reference.md#dikciz_config_diff) |
| [configGet](#configget) | [dikciz_config_get](command-reference.md#dikciz_config_get) |
| [configReplace](#configreplace) | [dikciz_config_replace](command-reference.md#dikciz_config_replace) |
| [configSeed](#configseed) | [dikciz_config_seed](command-reference.md#dikciz_config_seed) |
| [configSyncApply](#configsyncapply) | [dikciz_config_sync_apply](command-reference.md#dikciz_config_sync_apply) |
| [configSyncPublish](#configsyncpublish) | [dikciz_config_sync_publish](command-reference.md#dikciz_config_sync_publish) |
| [configSyncStatus](#configsyncstatus) | [dikciz_config_sync_status](command-reference.md#dikciz_config_sync_status) |
| [configValidate](#configvalidate) | [dikciz_config_validate](command-reference.md#dikciz_config_validate) |
| [contentBatch](#contentbatch) | [dikciz_content_batch](command-reference.md#dikciz_content_batch) |
| [contentQuery](#contentquery) | [dikciz_content_query](command-reference.md#dikciz_content_query) |
| [contentWrite](#contentwrite) | [dikciz_content_write](command-reference.md#dikciz_content_write) |
| [contextModeActivate](#contextmodeactivate) | [dikciz_context_mode_activate](command-reference.md#dikciz_context_mode_activate) |
| [contextModesGet](#contextmodesget) | [dikciz_context_modes_get](command-reference.md#dikciz_context_modes_get) |
| [contextModesUpdate](#contextmodesupdate) | [dikciz_context_modes_update](command-reference.md#dikciz_context_modes_update) |
| [controlPortsGet](#controlportsget) | [dikciz_control_ports_get](command-reference.md#dikciz_control_ports_get) |
| [controlPortsSet](#controlportsset) | [dikciz_control_ports_set](command-reference.md#dikciz_control_ports_set) |
| [controlStatus](#controlstatus) | [dikciz_control_status](command-reference.md#dikciz_control_status) |
| [crashLogs](#crashlogs) | [dikciz_crash_logs](command-reference.md#dikciz_crash_logs) |
| [customAppAlert](#customappalert) | [dikciz_custom_app_alert](command-reference.md#dikciz_custom_app_alert) |
| [customAppControl](#customappcontrol) | [dikciz_custom_app_control](command-reference.md#dikciz_custom_app_control) |
| [customAppEvent](#customappevent) | [dikciz_custom_app_event](command-reference.md#dikciz_custom_app_event) |
| [customAppInstall](#customappinstall) | [dikciz_custom_app_install](command-reference.md#dikciz_custom_app_install) |
| [customAppRead](#customappread) | [dikciz_custom_app_read](command-reference.md#dikciz_custom_app_read) |
| [customAppRuntime](#customappruntime) | [dikciz_custom_app_runtime](command-reference.md#dikciz_custom_app_runtime) |
| [customAppSchedule](#customappschedule) | [dikciz_custom_app_schedule](command-reference.md#dikciz_custom_app_schedule) |
| [customAppState](#customappstate) | [dikciz_custom_app_state](command-reference.md#dikciz_custom_app_state) |
| [customAppsList](#customappslist) | [dikciz_custom_apps_list](command-reference.md#dikciz_custom_apps_list) |
| [dataProjection](#dataprojection) | [dikciz_data_projection](command-reference.md#dikciz_data_projection) |
| [dataSurfaceGet](#datasurfaceget) | [dikciz_data_surface_get](command-reference.md#dikciz_data_surface_get) |
| [dataSurfaceUpdate](#datasurfaceupdate) | [dikciz_data_surface_update](command-reference.md#dikciz_data_surface_update) |
| [deviceConnectionClose](#deviceconnectionclose) | [dikciz_device_connection_close](command-reference.md#dikciz_device_connection_close) |
| [deviceConnectionExchange](#deviceconnectionexchange) | [dikciz_device_connection_exchange](command-reference.md#dikciz_device_connection_exchange) |
| [deviceConnectionOpen](#deviceconnectionopen) | [dikciz_device_connection_open](command-reference.md#dikciz_device_connection_open) |
| [deviceConnectionRead](#deviceconnectionread) | [dikciz_device_connection_read](command-reference.md#dikciz_device_connection_read) |
| [deviceConnectionsList](#deviceconnectionslist) | [dikciz_device_connections_list](command-reference.md#dikciz_device_connections_list) |
| [deviceInfo](#deviceinfo) | [dikciz_device_info](command-reference.md#dikciz_device_info) |
| [deviceState](#devicestate) | [dikciz_device_state](command-reference.md#dikciz_device_state) |
| [diagnostics](#diagnostics) | [dikciz_diagnostics](command-reference.md#dikciz_diagnostics) |
| [diagnosticsBundle](#diagnosticsbundle) | [dikciz_diagnostics_bundle](command-reference.md#dikciz_diagnostics_bundle) |
| [displayScreenshot](#displayscreenshot) | [dikciz_display_screenshot](command-reference.md#dikciz_display_screenshot) |
| [dndGet](#dndget) | [dikciz_dnd_get](command-reference.md#dikciz_dnd_get) |
| [dndSet](#dndset) | [dikciz_dnd_set](command-reference.md#dikciz_dnd_set) |
| [documentScan](#documentscan) | [dikciz_document_scan](command-reference.md#dikciz_document_scan) |
| [eventConsumerAck](#eventconsumerack) | [dikciz_event_consumer_ack](command-reference.md#dikciz_event_consumer_ack) |
| [eventConsumerForget](#eventconsumerforget) | [dikciz_event_consumer_forget](command-reference.md#dikciz_event_consumer_forget) |
| [eventConsumerRead](#eventconsumerread) | [dikciz_event_consumer_read](command-reference.md#dikciz_event_consumer_read) |
| [eventConsumersList](#eventconsumerslist) | [dikciz_event_consumers_list](command-reference.md#dikciz_event_consumers_list) |
| [eventJournalConfigure](#eventjournalconfigure) | [dikciz_event_journal_configure](command-reference.md#dikciz_event_journal_configure) |
| [eventJournalRead](#eventjournalread) | [dikciz_event_journal_read](command-reference.md#dikciz_event_journal_read) |
| [eventJournalStatus](#eventjournalstatus) | [dikciz_event_journal_status](command-reference.md#dikciz_event_journal_status) |
| [fileIndexRebuild](#fileindexrebuild) | [dikciz_file_index_rebuild](command-reference.md#dikciz_file_index_rebuild) |
| [fileIndexStatus](#fileindexstatus) | [dikciz_file_index_status](command-reference.md#dikciz_file_index_status) |
| [fileList](#filelist) | [dikciz_file_list](command-reference.md#dikciz_file_list) |
| [fileManage](#filemanage) | [dikciz_file_manage](command-reference.md#dikciz_file_manage) |
| [fileMkdir](#filemkdir) | [dikciz_file_mkdir](command-reference.md#dikciz_file_mkdir) |
| [fileRead](#fileread) | [dikciz_file_read](command-reference.md#dikciz_file_read) |
| [fileWrite](#filewrite) | [dikciz_file_write](command-reference.md#dikciz_file_write) |
| [find](#find) | [dikciz_find](command-reference.md#dikciz_find) |
| [frecencyExplain](#frecencyexplain) | [dikciz_frecency_explain](command-reference.md#dikciz_frecency_explain) |
| [frecencyGet](#frecencyget) | [dikciz_frecency_get](command-reference.md#dikciz_frecency_get) |
| [frecencyUpdate](#frecencyupdate) | [dikciz_frecency_update](command-reference.md#dikciz_frecency_update) |
| [geocode](#geocode) | [dikciz_geocode](command-reference.md#dikciz_geocode) |
| [geofenceDelete](#geofencedelete) | [dikciz_geofence_delete](command-reference.md#dikciz_geofence_delete) |
| [geofenceSave](#geofencesave) | [dikciz_geofence_save](command-reference.md#dikciz_geofence_save) |
| [geofencesList](#geofenceslist) | [dikciz_geofences_list](command-reference.md#dikciz_geofences_list) |
| [gesturesGet](#gesturesget) | [dikciz_gestures_get](command-reference.md#dikciz_gestures_get) |
| [gesturesUpdate](#gesturesupdate) | [dikciz_gestures_update](command-reference.md#dikciz_gestures_update) |
| [gnssStatus](#gnssstatus) | [dikciz_gnss_status](command-reference.md#dikciz_gnss_status) |
| [gridSet](#gridset) | [dikciz_grid_set](command-reference.md#dikciz_grid_set) |
| [healthPermissionsRequest](#healthpermissionsrequest) | [dikciz_health_permissions_request](command-reference.md#dikciz_health_permissions_request) |
| [healthRecordsAggregate](#healthrecordsaggregate) | [dikciz_health_records_aggregate](command-reference.md#dikciz_health_records_aggregate) |
| [healthRecordsCatalogue](#healthrecordscatalogue) | [dikciz_health_records_catalogue](command-reference.md#dikciz_health_records_catalogue) |
| [healthRecordsDelete](#healthrecordsdelete) | [dikciz_health_records_delete](command-reference.md#dikciz_health_records_delete) |
| [healthRecordsRead](#healthrecordsread) | [dikciz_health_records_read](command-reference.md#dikciz_health_records_read) |
| [healthRecordsWrite](#healthrecordswrite) | [dikciz_health_records_write](command-reference.md#dikciz_health_records_write) |
| [homeGet](#homeget) | [dikciz_home_get](command-reference.md#dikciz_home_get) |
| [htmlWidgetRendererCrash](#htmlwidgetrenderercrash) | [dikciz_html_widget_renderer_crash](command-reference.md#dikciz_html_widget_renderer_crash) |
| [imageRecognize](#imagerecognize) | [dikciz_image_recognize](command-reference.md#dikciz_image_recognize) |
| [imageStreamForget](#imagestreamforget) | [dikciz_image_stream_forget](command-reference.md#dikciz_image_stream_forget) |
| [imageStreamRead](#imagestreamread) | [dikciz_image_stream_read](command-reference.md#dikciz_image_stream_read) |
| [imageStreamStart](#imagestreamstart) | [dikciz_image_stream_start](command-reference.md#dikciz_image_stream_start) |
| [imageStreamStop](#imagestreamstop) | [dikciz_image_stream_stop](command-reference.md#dikciz_image_stream_stop) |
| [imageStreamsList](#imagestreamslist) | [dikciz_image_streams_list](command-reference.md#dikciz_image_streams_list) |
| [intent](#intent) | [dikciz_intent](command-reference.md#dikciz_intent) |
| [intentCatalogue](#intentcatalogue) | [dikciz_intent_catalogue](command-reference.md#dikciz_intent_catalogue) |
| [intentTyped](#intenttyped) | [dikciz_intent_typed](command-reference.md#dikciz_intent_typed) |
| [jobCancel](#jobcancel) | [dikciz_job_cancel](command-reference.md#dikciz_job_cancel) |
| [jobStart](#jobstart) | [dikciz_job_start](command-reference.md#dikciz_job_start) |
| [jobStatus](#jobstatus) | [dikciz_job_status](command-reference.md#dikciz_job_status) |
| [jobsList](#jobslist) | [dikciz_jobs_list](command-reference.md#dikciz_jobs_list) |
| [journeyControl](#journeycontrol) | [dikciz_journey_control](command-reference.md#dikciz_journey_control) |
| [journeyDelete](#journeydelete) | [dikciz_journey_delete](command-reference.md#dikciz_journey_delete) |
| [journeyRead](#journeyread) | [dikciz_journey_read](command-reference.md#dikciz_journey_read) |
| [journeysList](#journeyslist) | [dikciz_journeys_list](command-reference.md#dikciz_journeys_list) |
| [keepAwake](#keepawake) | [dikciz_keep_awake](command-reference.md#dikciz_keep_awake) |
| [keepAwakeRelease](#keepawakerelease) | [dikciz_keep_awake_release](command-reference.md#dikciz_keep_awake_release) |
| [launchApp](#launchapp) | [dikciz_launch_app](command-reference.md#dikciz_launch_app) |
| [launcherCatalogue](#launchercatalogue) | [dikciz_launcher_catalogue](command-reference.md#dikciz_launcher_catalogue) |
| [launcherHandoff](#launcherhandoff) | [dikciz_launcher_handoff](command-reference.md#dikciz_launcher_handoff) |
| [launcherLogsTail](#launcherlogstail) | [dikciz_launcher_logs_tail](command-reference.md#dikciz_launcher_logs_tail) |
| [layoutApply](#layoutapply) | [dikciz_layout_apply](command-reference.md#dikciz_layout_apply) |
| [lifecycleGet](#lifecycleget) | [dikciz_lifecycle_get](command-reference.md#dikciz_lifecycle_get) |
| [lifecycleStatus](#lifecyclestatus) | [dikciz_lifecycle_status](command-reference.md#dikciz_lifecycle_status) |
| [lifecycleUpdate](#lifecycleupdate) | [dikciz_lifecycle_update](command-reference.md#dikciz_lifecycle_update) |
| [limitsGet](#limitsget) | [dikciz_limits_get](command-reference.md#dikciz_limits_get) |
| [limitsSet](#limitsset) | [dikciz_limits_set](command-reference.md#dikciz_limits_set) |
| [listenerHeal](#listenerheal) | [dikciz_listener_heal](command-reference.md#dikciz_listener_heal) |
| [listenerKeepaliveGet](#listenerkeepaliveget) | [dikciz_listener_keepalive_get](command-reference.md#dikciz_listener_keepalive_get) |
| [listenerKeepaliveSet](#listenerkeepaliveset) | [dikciz_listener_keepalive_set](command-reference.md#dikciz_listener_keepalive_set) |
| [listenerStatus](#listenerstatus) | [dikciz_listener_status](command-reference.md#dikciz_listener_status) |
| [locationGet](#locationget) | [dikciz_location_get](command-reference.md#dikciz_location_get) |
| [loggingGet](#loggingget) | [dikciz_logging_get](command-reference.md#dikciz_logging_get) |
| [loggingSet](#loggingset) | [dikciz_logging_set](command-reference.md#dikciz_logging_set) |
| [longPress](#longpress) | [dikciz_long_press](command-reference.md#dikciz_long_press) |
| [mediaControl](#mediacontrol) | [dikciz_media_control](command-reference.md#dikciz_media_control) |
| [mediaSessionsList](#mediasessionslist) | [dikciz_media_sessions_list](command-reference.md#dikciz_media_sessions_list) |
| [microphoneRecord](#microphonerecord) | [dikciz_microphone_record](command-reference.md#dikciz_microphone_record) |
| [microphoneSession](#microphonesession) | [dikciz_microphone_session](command-reference.md#dikciz_microphone_session) |
| [microphoneStreamForget](#microphonestreamforget) | [dikciz_microphone_stream_forget](command-reference.md#dikciz_microphone_stream_forget) |
| [microphoneStreamRead](#microphonestreamread) | [dikciz_microphone_stream_read](command-reference.md#dikciz_microphone_stream_read) |
| [microphoneStreamStart](#microphonestreamstart) | [dikciz_microphone_stream_start](command-reference.md#dikciz_microphone_stream_start) |
| [microphoneStreamStop](#microphonestreamstop) | [dikciz_microphone_stream_stop](command-reference.md#dikciz_microphone_stream_stop) |
| [microphoneStreamsList](#microphonestreamslist) | [dikciz_microphone_streams_list](command-reference.md#dikciz_microphone_streams_list) |
| [museOpen](#museopen) | [dikciz_muse_open](command-reference.md#dikciz_muse_open) |
| [museStatus](#musestatus) | [dikciz_muse_status](command-reference.md#dikciz_muse_status) |
| [nasBackupRun](#nasbackuprun) | [dikciz_nas_backup_run](command-reference.md#dikciz_nas_backup_run) |
| [nativeDataStatus](#nativedatastatus) | [dikciz_native_data_status](command-reference.md#dikciz_native_data_status) |
| [nfcRead](#nfcread) | [dikciz_nfc_read](command-reference.md#dikciz_nfc_read) |
| [nfcStatus](#nfcstatus) | [dikciz_nfc_status](command-reference.md#dikciz_nfc_status) |
| [nfcTransceive](#nfctransceive) | [dikciz_nfc_transceive](command-reference.md#dikciz_nfc_transceive) |
| [nfcWrite](#nfcwrite) | [dikciz_nfc_write](command-reference.md#dikciz_nfc_write) |
| [notificationManage](#notificationmanage) | [dikciz_notification_manage](command-reference.md#dikciz_notification_manage) |
| [notificationsImportant](#notificationsimportant) | [dikciz_notifications_important](command-reference.md#dikciz_notifications_important) |
| [notificationsList](#notificationslist) | [dikciz_notifications_list](command-reference.md#dikciz_notifications_list) |
| [openAutomationSetup](#openautomationsetup) | [dikciz_open_automation_setup](command-reference.md#dikciz_open_automation_setup) |
| [ownShortcutsPublish](#ownshortcutspublish) | [dikciz_own_shortcuts_publish](command-reference.md#dikciz_own_shortcuts_publish) |
| [packageInfo](#packageinfo) | [dikciz_package_info](command-reference.md#dikciz_package_info) |
| [packagesWatch](#packageswatch) | [dikciz_packages_watch](command-reference.md#dikciz_packages_watch) |
| [pageManage](#pagemanage) | [dikciz_page_manage](command-reference.md#dikciz_page_manage) |
| [playbookActivate](#playbookactivate) | [dikciz_playbook_activate](command-reference.md#dikciz_playbook_activate) |
| [playbookDelete](#playbookdelete) | [dikciz_playbook_delete](command-reference.md#dikciz_playbook_delete) |
| [playbookRead](#playbookread) | [dikciz_playbook_read](command-reference.md#dikciz_playbook_read) |
| [playbookRollback](#playbookrollback) | [dikciz_playbook_rollback](command-reference.md#dikciz_playbook_rollback) |
| [playbookRun](#playbookrun) | [dikciz_playbook_run](command-reference.md#dikciz_playbook_run) |
| [playbookRuns](#playbookruns) | [dikciz_playbook_runs](command-reference.md#dikciz_playbook_runs) |
| [playbookSave](#playbooksave) | [dikciz_playbook_save](command-reference.md#dikciz_playbook_save) |
| [playbookValidate](#playbookvalidate) | [dikciz_playbook_validate](command-reference.md#dikciz_playbook_validate) |
| [playbooksList](#playbookslist) | [dikciz_playbooks_list](command-reference.md#dikciz_playbooks_list) |
| [policyConfirm](#policyconfirm) | [dikciz_policy_confirm](command-reference.md#dikciz_policy_confirm) |
| [policyGet](#policyget) | [dikciz_policy_get](command-reference.md#dikciz_policy_get) |
| [policySimulate](#policysimulate) | [dikciz_policy_simulate](command-reference.md#dikciz_policy_simulate) |
| [policyUpdate](#policyupdate) | [dikciz_policy_update](command-reference.md#dikciz_policy_update) |
| [policyValidate](#policyvalidate) | [dikciz_policy_validate](command-reference.md#dikciz_policy_validate) |
| [presenceGet](#presenceget) | [dikciz_presence_get](command-reference.md#dikciz_presence_get) |
| [privilegedAppState](#privilegedappstate) | [dikciz_privileged_app_state](command-reference.md#dikciz_privileged_app_state) |
| [privilegedAppops](#privilegedappops) | [dikciz_privileged_appops](command-reference.md#dikciz_privileged_appops) |
| [privilegedGet](#privilegedget) | [dikciz_privileged_get](command-reference.md#dikciz_privileged_get) |
| [privilegedPermission](#privilegedpermission) | [dikciz_privileged_permission](command-reference.md#dikciz_privileged_permission) |
| [privilegedRole](#privilegedrole) | [dikciz_privileged_role](command-reference.md#dikciz_privileged_role) |
| [privilegedSetting](#privilegedsetting) | [dikciz_privileged_setting](command-reference.md#dikciz_privileged_setting) |
| [privilegedState](#privilegedstate) | [dikciz_privileged_state](command-reference.md#dikciz_privileged_state) |
| [privilegedUpdate](#privilegedupdate) | [dikciz_privileged_update](command-reference.md#dikciz_privileged_update) |
| [profileSwitch](#profileswitch) | [dikciz_profile_switch](command-reference.md#dikciz_profile_switch) |
| [profilesList](#profileslist) | [dikciz_profiles_list](command-reference.md#dikciz_profiles_list) |
| [profilesUpdate](#profilesupdate) | [dikciz_profiles_update](command-reference.md#dikciz_profiles_update) |
| [providerCatalogue](#providercatalogue) | [dikciz_provider_catalogue](command-reference.md#dikciz_provider_catalogue) |
| [providerManage](#providermanage) | [dikciz_provider_manage](command-reference.md#dikciz_provider_manage) |
| [remoteAccessInfo](#remoteaccessinfo) | [dikciz_remote_access_info](command-reference.md#dikciz_remote_access_info) |
| [remoteAuthDisable](#remoteauthdisable) | [dikciz_remote_auth_disable](command-reference.md#dikciz_remote_auth_disable) |
| [remoteAuthEnable](#remoteauthenable) | [dikciz_remote_auth_enable](command-reference.md#dikciz_remote_auth_enable) |
| [remoteAuthStatus](#remoteauthstatus) | [dikciz_remote_auth_status](command-reference.md#dikciz_remote_auth_status) |
| [remoteTokens](#remotetokens) | [dikciz_remote_tokens](command-reference.md#dikciz_remote_tokens) |
| [requestDeviceAccess](#requestdeviceaccess) | [dikciz_request_device_access](command-reference.md#dikciz_request_device_access) |
| [reset](#reset) | [dikciz_config_reset](command-reference.md#dikciz_config_reset) |
| [resourceControl](#resourcecontrol) | [dikciz_resource_control](command-reference.md#dikciz_resource_control) |
| [resourceUsage](#resourceusage) | [dikciz_resource_usage](command-reference.md#dikciz_resource_usage) |
| [restart](#restart) | [dikciz_restart](command-reference.md#dikciz_restart) |
| [roleRequest](#rolerequest) | [dikciz_role_request](command-reference.md#dikciz_role_request) |
| [rolesList](#roleslist) | [dikciz_roles_list](command-reference.md#dikciz_roles_list) |
| [screenshot](#screenshot) | [dikciz_screenshot](command-reference.md#dikciz_screenshot) |
| [scriptAuthorityManage](#scriptauthoritymanage) | [dikciz_script_authority](command-reference.md#dikciz_script_authority) |
| [scriptLogs](#scriptlogs) | [dikciz_script_logs](command-reference.md#dikciz_script_logs) |
| [scriptManage](#scriptmanage) | [dikciz_script_manage](command-reference.md#dikciz_script_manage) |
| [scrollBy](#scrollby) | [dikciz_scroll_by](command-reference.md#dikciz_scroll_by) |
| [scrollTo](#scrollto) | [dikciz_scroll_to](command-reference.md#dikciz_scroll_to) |
| [searchCollections](#searchcollections) | [dikciz_search_collections](command-reference.md#dikciz_search_collections) |
| [searchIndex](#searchindex) | [dikciz_search_index](command-reference.md#dikciz_search_index) |
| [searchProviderExecute](#searchproviderexecute) | [dikciz_search_provider_execute](command-reference.md#dikciz_search_provider_execute) |
| [searchProvidersGet](#searchprovidersget) | [dikciz_search_providers_get](command-reference.md#dikciz_search_providers_get) |
| [searchProvidersQuery](#searchprovidersquery) | [dikciz_search_providers_query](command-reference.md#dikciz_search_providers_query) |
| [searchProvidersUpdate](#searchprovidersupdate) | [dikciz_search_providers_update](command-reference.md#dikciz_search_providers_update) |
| [searchQuery](#searchquery) | [dikciz_search_query](command-reference.md#dikciz_search_query) |
| [searchRead](#searchread) | [dikciz_search_read](command-reference.md#dikciz_search_read) |
| [selectPage](#selectpage) | [dikciz_select_page](command-reference.md#dikciz_select_page) |
| [sensorReadings](#sensorreadings) | [dikciz_sensor_readings](command-reference.md#dikciz_sensor_readings) |
| [sensorStreamRead](#sensorstreamread) | [dikciz_sensor_stream_read](command-reference.md#dikciz_sensor_stream_read) |
| [sensorStreamStart](#sensorstreamstart) | [dikciz_sensor_stream_start](command-reference.md#dikciz_sensor_stream_start) |
| [sensorStreamStatus](#sensorstreamstatus) | [dikciz_sensor_stream_status](command-reference.md#dikciz_sensor_stream_status) |
| [sensorStreamStop](#sensorstreamstop) | [dikciz_sensor_stream_stop](command-reference.md#dikciz_sensor_stream_stop) |
| [sensorTriggerStatus](#sensortriggerstatus) | [dikciz_sensor_trigger_status](command-reference.md#dikciz_sensor_trigger_status) |
| [setText](#settext) | [dikciz_set_text](command-reference.md#dikciz_set_text) |
| [shareInboxList](#shareinboxlist) | [dikciz_share_inbox_list](command-reference.md#dikciz_share_inbox_list) |
| [shareInboxManage](#shareinboxmanage) | [dikciz_share_inbox_manage](command-reference.md#dikciz_share_inbox_manage) |
| [shareSend](#sharesend) | [dikciz_share_send](command-reference.md#dikciz_share_send) |
| [shell](#shell) | [dikciz_shell](command-reference.md#dikciz_shell) |
| [shellSessionForget](#shellsessionforget) | [dikciz_shell_session_forget](command-reference.md#dikciz_shell_session_forget) |
| [shellSessionRead](#shellsessionread) | [dikciz_shell_session_read](command-reference.md#dikciz_shell_session_read) |
| [shellSessionStart](#shellsessionstart) | [dikciz_shell_session_start](command-reference.md#dikciz_shell_session_start) |
| [shellSessionStop](#shellsessionstop) | [dikciz_shell_session_stop](command-reference.md#dikciz_shell_session_stop) |
| [shellSessionsList](#shellsessionslist) | [dikciz_shell_sessions_list](command-reference.md#dikciz_shell_sessions_list) |
| [shellStream](#shellstream) | [dikciz_shell_stream](command-reference.md#dikciz_shell_stream) |
| [shellStreamStop](#shellstreamstop) | [dikciz_shell_stream_stop](command-reference.md#dikciz_shell_stream_stop) |
| [shizukuStatus](#shizukustatus) | [dikciz_shizuku_status](command-reference.md#dikciz_shizuku_status) |
| [shortcutLaunch](#shortcutlaunch) | [dikciz_shortcut_launch](command-reference.md#dikciz_shortcut_launch) |
| [shortcutPin](#shortcutpin) | [dikciz_shortcut_pin](command-reference.md#dikciz_shortcut_pin) |
| [simList](#simlist) | [dikciz_sim_list](command-reference.md#dikciz_sim_list) |
| [smsSend](#smssend) | [dikciz_sms_send](command-reference.md#dikciz_sms_send) |
| [smsStatus](#smsstatus) | [dikciz_sms_status](command-reference.md#dikciz_sms_status) |
| [snapshot](#snapshot) | [dikciz_snapshot](command-reference.md#dikciz_snapshot) |
| [sosControl](#soscontrol) | [dikciz_sos_control](command-reference.md#dikciz_sos_control) |
| [sosPlanSave](#sosplansave) | [dikciz_sos_plan_save](command-reference.md#dikciz_sos_plan_save) |
| [sosPreview](#sospreview) | [dikciz_sos_preview](command-reference.md#dikciz_sos_preview) |
| [sosStatus](#sosstatus) | [dikciz_sos_status](command-reference.md#dikciz_sos_status) |
| [speechLanguages](#speechlanguages) | [dikciz_speech_languages](command-reference.md#dikciz_speech_languages) |
| [speechModelDownload](#speechmodeldownload) | [dikciz_speech_model_download](command-reference.md#dikciz_speech_model_download) |
| [speechModelStatus](#speechmodelstatus) | [dikciz_speech_model_status](command-reference.md#dikciz_speech_model_status) |
| [speechRecognitionStatus](#speechrecognitionstatus) | [dikciz_speech_recognition_status](command-reference.md#dikciz_speech_recognition_status) |
| [speechRecognitionStop](#speechrecognitionstop) | [dikciz_speech_recognition_stop](command-reference.md#dikciz_speech_recognition_stop) |
| [speechRecognize](#speechrecognize) | [dikciz_speech_recognize](command-reference.md#dikciz_speech_recognize) |
| [speechSpeak](#speechspeak) | [dikciz_speech_speak](command-reference.md#dikciz_speech_speak) |
| [speechStop](#speechstop) | [dikciz_speech_stop](command-reference.md#dikciz_speech_stop) |
| [speechStreamForget](#speechstreamforget) | [dikciz_speech_stream_forget](command-reference.md#dikciz_speech_stream_forget) |
| [speechStreamRead](#speechstreamread) | [dikciz_speech_stream_read](command-reference.md#dikciz_speech_stream_read) |
| [speechStreamStart](#speechstreamstart) | [dikciz_speech_stream_start](command-reference.md#dikciz_speech_stream_start) |
| [speechStreamStop](#speechstreamstop) | [dikciz_speech_stream_stop](command-reference.md#dikciz_speech_stream_stop) |
| [speechStreamsList](#speechstreamslist) | [dikciz_speech_streams_list](command-reference.md#dikciz_speech_streams_list) |
| [speechSynthesize](#speechsynthesize) | [dikciz_speech_synthesize](command-reference.md#dikciz_speech_synthesize) |
| [speechVoices](#speechvoices) | [dikciz_speech_voices](command-reference.md#dikciz_speech_voices) |
| [stateDiff](#statediff) | [dikciz_state_diff](command-reference.md#dikciz_state_diff) |
| [stateSnapshot](#statesnapshot) | [dikciz_state_snapshot](command-reference.md#dikciz_state_snapshot) |
| [systemSetting](#systemsetting) | [dikciz_system_setting](command-reference.md#dikciz_system_setting) |
| [tap](#tap) | [dikciz_tap](command-reference.md#dikciz_tap) |
| [taskerRun](#taskerrun) | [dikciz_tasker_run](command-reference.md#dikciz_tasker_run) |
| [termuxRun](#termuxrun) | [dikciz_termux_run](command-reference.md#dikciz_termux_run) |
| [termuxStatus](#termuxstatus) | [dikciz_termux_status](command-reference.md#dikciz_termux_status) |
| [themeApply](#themeapply) | [dikciz_theme_apply](command-reference.md#dikciz_theme_apply) |
| [tokenLifecycle](#tokenlifecycle) | [dikciz_token_lifecycle](command-reference.md#dikciz_token_lifecycle) |
| [torchControl](#torchcontrol) | [dikciz_torch_control](command-reference.md#dikciz_torch_control) |
| [tsnetSet](#tsnetset) | [dikciz_tsnet_set](command-reference.md#dikciz_tsnet_set) |
| [tsnetStatus](#tsnetstatus) | [dikciz_tsnet_status](command-reference.md#dikciz_tsnet_status) |
| [uiDump](#uidump) | [dikciz_ui_dump](command-reference.md#dikciz_ui_dump) |
| [undoApply](#undoapply) | [dikciz_undo_apply](command-reference.md#dikciz_undo_apply) |
| [undoList](#undolist) | [dikciz_undo_list](command-reference.md#dikciz_undo_list) |
| [undoPreview](#undopreview) | [dikciz_undo_preview](command-reference.md#dikciz_undo_preview) |
| [updateCheck](#updatecheck) | [dikciz_update_check](command-reference.md#dikciz_update_check) |
| [usageAnalytics](#usageanalytics) | [dikciz_usage_analytics](command-reference.md#dikciz_usage_analytics) |
| [usbDevices](#usbdevices) | [dikciz_usb_devices](command-reference.md#dikciz_usb_devices) |
| [usbRequestAccess](#usbrequestaccess) | [dikciz_usb_request_access](command-reference.md#dikciz_usb_request_access) |
| [usbTransfer](#usbtransfer) | [dikciz_usb_transfer](command-reference.md#dikciz_usb_transfer) |
| [ussdRequest](#ussdrequest) | [dikciz_ussd_request](command-reference.md#dikciz_ussd_request) |
| [verifiedAction](#verifiedaction) | [dikciz_verified_action](command-reference.md#dikciz_verified_action) |
| [vibrationControl](#vibrationcontrol) | [dikciz_vibration_control](command-reference.md#dikciz_vibration_control) |
| [waitFor](#waitfor) | [dikciz_wait_for](command-reference.md#dikciz_wait_for) |
| [wake](#wake) | [dikciz_wake](command-reference.md#dikciz_wake) |
| [widgetGet](#widgetget) | [dikciz_widget_get](command-reference.md#dikciz_widget_get) |
| [widgetManage](#widgetmanage) | [dikciz_widget_manage](command-reference.md#dikciz_widget_manage) |
| [widgetMove](#widgetmove) | [dikciz_widget_move](command-reference.md#dikciz_widget_move) |
| [widgetResize](#widgetresize) | [dikciz_widget_resize](command-reference.md#dikciz_widget_resize) |
| [wifiConnectionStart](#wificonnectionstart) | [dikciz_wifi_connection_start](command-reference.md#dikciz_wifi_connection_start) |
| [wifiConnectionStatus](#wificonnectionstatus) | [dikciz_wifi_connection_status](command-reference.md#dikciz_wifi_connection_status) |
| [wifiConnectionStop](#wificonnectionstop) | [dikciz_wifi_connection_stop](command-reference.md#dikciz_wifi_connection_stop) |
| [wifiConnectionsList](#wificonnectionslist) | [dikciz_wifi_connections_list](command-reference.md#dikciz_wifi_connections_list) |
| [wifiHotspotStart](#wifihotspotstart) | [dikciz_wifi_hotspot_start](command-reference.md#dikciz_wifi_hotspot_start) |
| [wifiHotspotStatus](#wifihotspotstatus) | [dikciz_wifi_hotspot_status](command-reference.md#dikciz_wifi_hotspot_status) |
| [wifiHotspotStop](#wifihotspotstop) | [dikciz_wifi_hotspot_stop](command-reference.md#dikciz_wifi_hotspot_stop) |
| [wifiNetworksConfigure](#wifinetworksconfigure) | [dikciz_wifi_networks_configure](command-reference.md#dikciz_wifi_networks_configure) |
| [wifiScan](#wifiscan) | [dikciz_wifi_scan](command-reference.md#dikciz_wifi_scan) |
| [wifiScanResults](#wifiscanresults) | [dikciz_wifi_scan_results](command-reference.md#dikciz_wifi_scan_results) |

## accessibilityAction

Run one supported action on a node from an unexpired accessibility snapshot.

MCP: [`dikciz_accessibility_action`](command-reference.md#dikciz_accessibility_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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

Perform one accessibility gesture (tap, hold, doubleTap, swipe, twoFingerSwipe) against an unexpired accessibility snapshot. Explicit per-gesture selector grant only; ui.control does not include gestures. Requires the owner to have enabled Frecency in Android Accessibility settings and the phone-only second gate in Privileged settings; presence-gated like other input injection.

MCP: [`dikciz_accessibility_gesture`](command-reference.md#dikciz_accessibility_gesture). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.accessibilityGesture` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.tap` | gesture=tap | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.hold` | gesture=hold | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.doubleTap` | gesture=doubleTap | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.swipe` | gesture=swipe | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.accessibilityGesture.gesture.twoFingerSwipe` | gesture=twoFingerSwipe | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## accessibilityGlobalAction

Perform one accessibility global action (back, home, recents, notifications, quickSettings, lockScreen, takeScreenshot). Explicit per-action selector grant only; lockScreen and takeScreenshot are never in any bundle, and ui.control does not include global actions. takeScreenshot triggers the system screenshot only; no image is returned. Requires Android accessibility enable plus the phone-only second gate; presence-gated.

MCP: [`dikciz_accessibility_global_action`](command-reference.md#dikciz_accessibility_global_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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

MCP: [`dikciz_accessibility_snapshot`](command-reference.md#dikciz_accessibility_snapshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.accessibilitySnapshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## activityCancel

Request best-effort thread interruption of one running activity. Does not roll back completed effects or prove Android stopped work. Poll activityRead. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_activity_cancel`](command-reference.md#dikciz_activity_cancel). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.activityCancel` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## activityConfigure

Configure audit retention (retentionDays 1..90, maximumRecords 100..100000) and optionally rotate audit keys (new digest epoch; old chain keys retained for verification). Owner-only even for explicit-grant holders. Explicit command.activityConfigure grant only.

MCP: [`dikciz_activity_configure`](command-reference.md#dikciz_activity_configure). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.activityConfigure` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## activityRead

Read persistent command metadata without arguments or payloads, joined with audit fields (argumentsDigest, digestEpoch, authorizedBy, parentActivityId, seq/prevHash/rowHash, auditKind) when available. Filters: actor, outcome, command, since/until epoch milliseconds, mutatingOnly. Denied attempts coalesce per minute window into chained summaries plus live aggregates flagged unfinalised. Every response carries the audit chain head and prune checkpoint; verifyChain=true verifies the returned page plus checkpoint continuity. Retention is configurable with activityConfigure (default 7 days / 10000 records). Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_activity_read`](command-reference.md#dikciz_activity_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.activityRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## addWidget

Place one new item in the first fitting free cells of pageId, or the selected page when omitted. For appGroup, pass components from dikciz_app_catalogue and an optional title. For html, packageId optionally instantiates a widget-library template from dikciz_launcher_catalogue (source, height mode and default span come from the template; title overrides its title). Returns the saved address and cell. Rejects locked or full pages without writing.

MCP: [`dikciz_add_widget`](command-reference.md#dikciz_add_widget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.addWidget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.addWidget.widgetType.html` | widgetType=html | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.addWidget.widgetType.appGroup` | widgetType=appGroup | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.addWidget.widgetType.scriptDashboard` | widgetType=scriptDashboard | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardManage

Dismiss or snooze one of your own agent cards. Acting on a card (approve/decline) is the owner tap only and cannot be done through this tool.

MCP: [`dikciz_agent_card_manage`](command-reference.md#dikciz_agent_card_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardManage.action.dismiss` | action=dismiss | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardManage.action.snooze` | action=snooze | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardPost

Post a structured proactive agent card to the home surface: kind briefing/alert/approval/status, priority low/normal/high/urgent, plain-text title/body, mandatory expiry, optional dedupeKey (re-posting updates your card; kind/actions and, for approvals, title/body cannot change on update), and at most 4 allowlisted actions (approve, decline, dismiss, snooze, openPage, launchApp, openUrl https, openMuse with museOpen authority). Cards are data, never HTML or arbitrary intents. Approval cards require approve+decline and only record the owner decision on the change feed; card actions require a real owner touch and cannot be tapped by automation. Subject to owner quiet hours, scoped priority cap and per-actor anti-spam rate limits. Explicit command.agentCardPost grant or agentCards.post.

MCP: [`dikciz_agent_card_post`](command-reference.md#dikciz_agent_card_post). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardPost` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardsList

List agent cards visible to this actor (scoped actors see only their own; owner sees all), priority-ordered, with state, expiry, visibility under quiet hours and resolution. includeResolved reports recently resolved cards.

MCP: [`dikciz_agent_cards_list`](command-reference.md#dikciz_agent_cards_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## agentCardsPolicy

Get or set the owner agent-card posting policy: quiet hours (device-local minutes), urgent during quiet hours, maximum active cards, per-actor hourly/daily post caps and the maximum priority scoped actors may post. A corrupt policy fails closed and is reported as policyCorrupt; set repairs it. Set is owner-only in the handler whatever grant is presented; policy is private state outside configuration, backup and sync.

MCP: [`dikciz_agent_cards_policy`](command-reference.md#dikciz_agent_cards_policy). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.agentCardsPolicy` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardsPolicy.action.get` | action=get | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.agentCardsPolicy.action.set` | action=set | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## androidApiCallback

Create a public SDK interface callback that records typed invocations for androidApiObjects. returns maps exact callback overload ids to constant return values; unspecified non-void callbacks are rejected. No scripts run on Binder threads. Register with a writable SDK call and unregister before releasing. Public non-final SDK callback classes use a generated subclass. Constructor defaults to new(); select an exact SDK constructor when arguments are needed.

MCP: [`dikciz_android_api_callback`](command-reference.md#dikciz_android_api_callback). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.androidApiCallback` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## androidApiDiscover

Discover pinned public Android SDK classes, exact signatures, permission annotations and runtime availability. No API is invoked. Omit className for a page of classes; supply it for members, including inherited overloads. Read-only callers see only approved read members. Unknown members default to write access. Discovery is a catalogue, not a claim that Android grants every permission or supports every hardware feature.

MCP: [`dikciz_android_api_discover`](command-reference.md#dikciz_android_api_discover). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.androidApiDiscover` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## androidApiInvoke

Invoke a public SDK method, constructor or field read/set with writable access. Select an exact discovered member. Set a mutable field with set:NAME and one argument. Android permissions, roles, hardware and foreground restrictions still apply. Raw filesystem, private app storage, reflection and dynamic code APIs are excluded; use the dedicated protected file/shell APIs. Wrap long operations in jobStart. No automatic replay after process death.

MCP: [`dikciz_android_api_invoke`](command-reference.md#dikciz_android_api_invoke). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.androidApiInvoke` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## androidApiObjects

Read one page of process-owned SDK object handles, indexed array/list/map/text contents or callback events for objectRef. Poll using afterSequence. Handles and callback events do not survive process restart. Callbacks never execute commands automatically.

MCP: [`dikciz_android_api_objects`](command-reference.md#dikciz_android_api_objects). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.androidApiObjects` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## androidApiRead

Invoke one explicitly approved SDK read operation. Always rejects mutating or unaudited members with read_only_violation before resolving arguments or invoking Android, even outside read-only conversations. Discover the exact member and parameter list first. Permission annotations are advisory; Android remains authoritative.

MCP: [`dikciz_android_api_read`](command-reference.md#dikciz_android_api_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.androidApiRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## androidApiRelease

Release one SDK object handle. close=true explicitly calls AutoCloseable.close when supported. Unregister listeners and stop hardware sessions through their SDK cleanup methods before release. Release does not pretend to undo Android side effects.

MCP: [`dikciz_android_api_release`](command-reference.md#dikciz_android_api_release). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.androidApiRelease` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## apkInstall

Submit one readable standalone APK, up to 512 MiB, to Android PackageInstaller. Android may require unknown-source access and confirmation. Poll dikciz_apk_install_status for the actual outcome.

MCP: [`dikciz_apk_install`](command-reference.md#dikciz_apk_install). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.apkInstall` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## apkInstallCancel

Abandon a still-cancellable Frecency-owned APK installation session, including staging and pending confirmation. Returns cancellationAccepted=false when terminal or too late. Poll apkInstallStatus for the actual outcome. Never uninstalls an installed package.

MCP: [`dikciz_apk_install_cancel`](command-reference.md#dikciz_apk_install_cancel). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.apkInstallCancel` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## apkInstallSet

Install one base APK followed by its split APKs in one Android PackageInstaller transaction. apks contains 1..32 unique files, at most 512 MiB each and 1 GiB total; optional SHA-256 is checked while staging. The first file must be a base APK. Android validates split names, signatures, versions and compatibility at commit and retains owner confirmation. Poll apkInstallStatus for actual outcome; queued is not installed.

MCP: [`dikciz_apk_install_set`](command-reference.md#dikciz_apk_install_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.apkInstallSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## apkInstallStatus

Read the actual Android outcome for one installation submitted by Frecency. Submission or pending confirmation is not successful installation.

MCP: [`dikciz_apk_install_status`](command-reference.md#dikciz_apk_install_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.apkInstallStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appAction

Run one app action on a launchable component: launch, addShortcut, appInfo, uninstall, or forceStop. Force stop needs root and reports root_unavailable otherwise. Uninstall hands off to Android, which asks for its own confirmation.

MCP: [`dikciz_app_action`](command-reference.md#dikciz_app_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appAction` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.launch` | action=launch | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.addShortcut` | action=addShortcut | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.appInfo` | action=appInfo | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.uninstall` | action=uninstall | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appAction.action.forceStop` | action=forceStop | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appCatalogue

List the launcher app catalogue with stable semantic IDs, human labels, package names, and components, plus the supported app actions. Optional query filters on label and package name; with usage authority, query matches rank by text-match quality then frecency. offset/limit page the result (follow nextOffset while hasMore); entryCount is the full match count. sort is label (default), foreground (descending foregroundMilliseconds over windowDays, default 7; falls back to label order with null values when usage access is missing) or frecency (pins first in config order, then model score with frecencyScore per entry, excluded packages removed; needs explicit command.appCatalogue.sort.frecency, command.appCatalogue, or apps.read.v3; non-owner scores are rounded to two decimals). Hidden apps are excluded unless includeHidden is true, which needs frecency/hidden authority (apps.read.v3, launcher.read.v3, launcher.edit.v4, command.frecencyGet, command.appCatalogue or command.configGet); entries then carry hidden flags. Hide is presentation, not access control.

MCP: [`dikciz_app_catalogue`](command-reference.md#dikciz_app_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appCatalogue.sort.label` | sort=label | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appCatalogue.sort.foreground` | sort=foreground | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appCatalogue.sort.frecency` | sort=frecency | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appIcon

Read a launchable activity icon as a bounded PNG. Use a component from appCatalogue. sizePixels defaults to 64 and accepts 16 through 128. Works through the shared HTML and network command API.

MCP: [`dikciz_app_icon`](command-reference.md#dikciz_app_icon). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appIcon` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appShortcuts

Launcher shortcut catalogue via LauncherApps. Requires Frecency to be the default launcher (shortcut-host permission); when not held the blocker is reported and no partial data returns. Hidden apps are excluded without hidden authority. Labels are app-supplied text, bounded, never markup. Explicit command.appShortcuts grant or apps.read.v4.

MCP: [`dikciz_app_shortcuts`](command-reference.md#dikciz_app_shortcuts). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appShortcuts` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachineActivate

Owner-only activation administration for one app state machine: activate pins the exact revision, deactivate removes the pin, resetRunState clears its cursor and run records. Explicit grants are inert for scoped tokens and scripts.

MCP: [`dikciz_app_state_machine_activate`](command-reference.md#dikciz_app_state_machine_activate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachineActivate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appStateMachineActivate.action.activate` | action=activate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appStateMachineActivate.action.deactivate` | action=deactivate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appStateMachineActivate.action.resetRunState` | action=resetRunState | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachineAdvance

Advance one owner-activated app state machine: derive from the journal, and if an action-bearing transition is pending, execute its allowlisted action verified through the full pipeline under your actor, then move the cursor past its event. No pending transition is an idempotent no-op. dryRun reports the pending plan without acting. Needs explicit command.appStateMachineAdvance plus the inner action and detection grants.

MCP: [`dikciz_app_state_machine_advance`](command-reference.md#dikciz_app_state_machine_advance). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachineAdvance` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachineDelete

Delete one app state machine definition with expectedRevision CAS. Explicit command.appStateMachineDelete grant only.

MCP: [`dikciz_app_state_machine_delete`](command-reference.md#dikciz_app_state_machine_delete). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachineDelete` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachineRead

Read one app state machine definition with revision and activation state. Needs playbooks.read or the explicit command.appStateMachineRead grant.

MCP: [`dikciz_app_state_machine_read`](command-reference.md#dikciz_app_state_machine_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachineRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachineSave

Save one app state machine definition with expectedRevision CAS. Saving never activates. Explicit command.appStateMachineSave grant only.

MCP: [`dikciz_app_state_machine_save`](command-reference.md#dikciz_app_state_machine_save). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachineSave` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachineStatus

Derive one app state machine's current state by replaying durable journal events from its cursor: passive transitions apply, the first action-bearing transition is reported pending (never executed unattended), and live state detection is reported alongside. Pure read; idempotent. Needs playbooks.read or the explicit command.appStateMachineStatus grant. Works in safe mode.

MCP: [`dikciz_app_state_machine_status`](command-reference.md#dikciz_app_state_machine_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachineStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachineValidate

Dry-run validate an app state machine document (or a stored id): per-app package, event transitions, closed action allowlist, reachability. Writes nothing. Needs playbooks.read or the explicit command.appStateMachineValidate grant. Works in safe mode.

MCP: [`dikciz_app_state_machine_validate`](command-reference.md#dikciz_app_state_machine_validate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachineValidate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appStateMachinesList

List per-app state machine definitions with package, states, revision and activation state. Needs playbooks.read or the explicit command.appStateMachinesList grant. Works in safe mode.

MCP: [`dikciz_app_state_machines_list`](command-reference.md#dikciz_app_state_machines_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appStateMachinesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appearanceGet

Read appearance by scope: widgetDefault (default widget style), background (launcher background), themeFile (one theme document by themeId; explicit command.appearanceGet grant only, never bundle authority). launcher.read.v5 for the first two scopes.

MCP: [`dikciz_appearance_get`](command-reference.md#dikciz_appearance_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appearanceGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceGet.scope.widgetDefault` | scope=widgetDefault | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceGet.scope.background` | scope=background | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceGet.scope.themeFile` | scope=themeFile | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## appearanceSet

Write appearance by scope: widgetDefault or background (launcher.edit.v6). document is the style/background object; clear=true resets background to none or the widget default style to factory. scope=themeFile is refused: theme-file write has no undo pre-image this tranche. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`dikciz_appearance_set`](command-reference.md#dikciz_appearance_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.appearanceSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceSet.scope.widgetDefault` | scope=widgetDefault | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceSet.scope.background` | scope=background | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.appearanceSet.scope.themeFile` | scope=themeFile | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## assistantLibrary

Discover owner and bundled skills, agents and rules. list returns metadata. loadSkill uses an exact enabled skill name and returns its Markdown, directory and revision. read uses a relative path for exact UTF-8 files. Instructions are read fresh by external agent sessions and cannot raise tool permissions.

MCP: [`dikciz_assistant_library`](command-reference.md#dikciz_assistant_library). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.assistantLibrary` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.assistantLibrary.action.list` | action=list | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.assistantLibrary.action.inspect` | action=inspect | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.assistantLibrary.action.read` | action=read | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.assistantLibrary.action.loadSkill` | action=loadSkill | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## assistantLibraryManage

Atomically save, enable, disable or delete one assistant instruction. Requires expectedRevision from assistantLibrary read; empty string means create only. save requires text; setEnabled requires enabled. Disabling renames to .disabled. Delete preserves support files. Bundled instructions are immutable; copy to an owner path to customize. Rule and skill catalogs are read fresh by external agent sessions. Instructions cannot elevate permissions.

MCP: [`dikciz_assistant_library_manage`](command-reference.md#dikciz_assistant_library_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.assistantLibraryManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.assistantLibraryManage.action.save` | action=save | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.assistantLibraryManage.action.setEnabled` | action=setEnabled | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.assistantLibraryManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## assistantLibraryValidate

Validate a candidate UTF-8 skill, agent or rule without saving it. Supply a relative assistant path and full text. Validation does not grant permission or run instructions.

MCP: [`dikciz_assistant_library_validate`](command-reference.md#dikciz_assistant_library_validate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.assistantLibraryValidate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## audioDevices

List Android audio input and output devices, sample rates and channel counts.

MCP: [`dikciz_audio_devices`](command-reference.md#dikciz_audio_devices). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.audioDevices` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## audioPlayback

Manage one process-owned local audio playback session. play prepares asynchronously; poll status for playing/completed/failed. Supports pause/resume, seek, volume and stop, owner-selected output, audio focus and a maximum lifetime. Sessions do not survive process death. Does not play URLs or bypass Android routing/focus restrictions.

MCP: [`dikciz_audio_playback`](command-reference.md#dikciz_audio_playback). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.audioPlayback` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.audioPlayback.action.play` | action=play | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.audioPlayback.action.status` | action=status | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.audioPlayback.action.pause` | action=pause | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.audioPlayback.action.resume` | action=resume | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.audioPlayback.action.seek` | action=seek | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.audioPlayback.action.volume` | action=volume | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.audioPlayback.action.stop` | action=stop | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationDispatch

Run the same typed action array used by an HTML widget or Lua script. Action fields: dikciz://docs/guides/actions-state; Accessibility actions and humanized gestures: dikciz://docs/guides/actions-ui.

MCP: [`dikciz_automation_dispatch`](command-reference.md#dikciz_automation_dispatch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationDispatch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationHistory

Browse persistent causal automation metadata with seven-day/20000-record retention. Exact optional kind/name/outcome/traceId/recordId filters; newest first, limit/offset pagination. Links event to handler and command via traceId and parentId. No request arguments or payloads. Payload retention is separate. History starts at installation; it is not an audit of every Android action.

MCP: [`dikciz_automation_history`](command-reference.md#dikciz_automation_history). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationHistory` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationHistoryEvent

Read a retained event payload by automationHistory event recordId. This grant discloses all event sources; current Android source permissions are rechecked. Expired, omitted or restarted journal payloads fail explicitly.

MCP: [`dikciz_automation_history_event`](command-reference.md#dikciz_automation_history_event). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationHistoryEvent` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationRuleDelete

Delete one saved visual rule, its Lua script and owned subscription. In-flight work may finish. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_automation_rule_delete`](command-reference.md#dikciz_automation_rule_delete). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationRuleDelete` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationRulePreview

Compile a visual rule into Lua and simulate it with the optional sample payload. Returns proposed commands without touching Android. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_automation_rule_preview`](command-reference.md#dikciz_automation_rule_preview). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationRulePreview` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationRuleSave

Validate and save a visual automation rule, Lua source and least-source-capability subscription. Disabled by default. Explicit enabled=true activates future events after reload. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_automation_rule_save`](command-reference.md#dikciz_automation_rule_save). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationRuleSave` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationRulesList

List saved visual rule definitions. Lua remains editable through the script editor.

MCP: [`dikciz_automation_rules_list`](command-reference.md#dikciz_automation_rules_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationRulesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationServiceSync

Re-evaluate the current automation policy and ask the private Android service to reload its public configuration.

MCP: [`dikciz_automation_service_sync`](command-reference.md#dikciz_automation_service_sync). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationServiceSync` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationSimulate

Simulate current Lua/JavaScript source, scriptId or appId against event {type,payload,source?,timestampMilliseconds?,coalescingKey?} or recorded event recordId. Exactly one source target required. Never executes intercepted commands or returned actions and never saves state. Optional ordered replies [{type,result}] supply fake command results. Returns captured commands, action kinds, sourceRevision and outcome. A sample is untrusted data; replay uses current source, not historical source. This grant can read recorded event payloads from all sources subject to current Android permissions.

MCP: [`dikciz_automation_simulate`](command-reference.md#dikciz_automation_simulate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationSimulate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.automationSimulate.language.lua` | language=lua | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.automationSimulate.language.javascript` | language=javascript | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationStatus

Read typed automation capabilities, event requirements, available sensors, and relevant Android access state.

MCP: [`dikciz_automation_status`](command-reference.md#dikciz_automation_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## automationTrigger

Queue one fixed manual event for an enabled configured script with a matching policy and subscription.

MCP: [`dikciz_automation_trigger`](command-reference.md#dikciz_automation_trigger). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.automationTrigger` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupCreate

Create an AES-GCM encrypted portable home, widget-state, Lua, custom-app files/state/runtime and assistant skills/rules/agents snapshot. Passphrase required. Remote credentials and control ports always remain outside backups. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_backup_create`](command-reference.md#dikciz_backup_create). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupCreate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupPreview

Decrypt and validate an archive into protected staging without replacing current state. Returns counts, previewId and sha256 for explicit restore confirmation. Preview expires after 15 minutes. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_backup_preview`](command-reference.md#dikciz_backup_preview). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupPreview` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupRestore

Replace home from a validated preview, with rollback recovery and an undo-journal entry for the previous configuration document (partial scope: assets and custom-app runtime are not in the undo pre-image; owner allowWithoutUndo proceeds when the pre-image exceeds the journal cap). A legacy chat section in an older archive is ignored. Requires previewId, exact sha256 and confirm=true. Future automation remains disabled unless activateAutomation=true. Imported pending or claimed app timers always require review; active alerts and native sessions are not resumed. Remote auth and ports remain.

MCP: [`dikciz_backup_restore`](command-reference.md#dikciz_backup_restore). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupRestore` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## backupsList

List encrypted archive paths and metadata without reading contents. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_backups_list`](command-reference.md#dikciz_backups_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.backupsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bluetoothDevices

List paired Bluetooth devices with actual bond state. Does not scan, pair or connect.

MCP: [`dikciz_bluetooth_devices`](command-reference.md#dikciz_bluetooth_devices). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bluetoothDevices` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bluetoothExchange

Connect one RFCOMM service, optionally write bytes, then read one bounded chunk and close. Requires a device address and service UUID. Secure pairing/encryption defaults on. The deadline closes the owned socket. Errors can follow partial external writes; do not retry automatically.

MCP: [`dikciz_bluetooth_exchange`](command-reference.md#dikciz_bluetooth_exchange). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bluetoothExchange` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bluetoothGatt

Connect a selected BLE peer for paginated GATT discovery, characteristic/descriptor read/write or bounded notification observation. Uses an owned connection with a deadline, then disconnects/closes. UUID ambiguity requires discovered instance IDs. Writes may have partial effects. Owner Bluetooth access and peripheral security still apply.

MCP: [`dikciz_bluetooth_gatt`](command-reference.md#dikciz_bluetooth_gatt). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bluetoothGatt` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothGatt.action.discover` | action=discover | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothGatt.action.read` | action=read | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothGatt.action.write` | action=write | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothGatt.action.readDescriptor` | action=readDescriptor | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothGatt.action.writeDescriptor` | action=writeDescriptor | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothGatt.action.observe` | action=observe | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bluetoothPair

Ask Android to start pairing with a selected Bluetooth address. Owner PIN/confirmation may be required. submitted is not paired; inspect bluetoothDevices for the final bond.

MCP: [`dikciz_bluetooth_pair`](command-reference.md#dikciz_bluetooth_pair). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bluetoothPair` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bluetoothScan

Observe nearby BLE or classic devices during a bounded scan window. Requires Android Bluetooth access, plus location on older Android. Returns actual observed address/name/type/bond/RSSI metadata. Stops only its own scan.

MCP: [`dikciz_bluetooth_scan`](command-reference.md#dikciz_bluetooth_scan). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bluetoothScan` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothScan.mode.ble` | mode=ble | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.bluetoothScan.mode.classic` | mode=classic | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bridgesGet

Read bridge enablement, allowlists, destinations, dormant-holder suspension and inbound counters. Owner-only and non-delegable: explicit command.bridgesGet grants are inert. Secrets are never returned (presence and rotation time only). Works in safe mode.

MCP: [`dikciz_bridges_get`](command-reference.md#dikciz_bridges_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bridgesGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## bridgesUpdate

Update bridge allowlists/destinations (owner only, sensitive admin). Enabling or disabling a bridge, Tasker secret rotation, dormant-holder reaffirmation and corrupt-state reset are phone-only enrolment acts and are refused for owner tokens and jobs. patch fields: termux{enabled,allowedRoots}, tasker{enabled,inboundEnabled,allowedTasks,rotateSecret,revokePluginMappings}, muse{enabled}, share{enabled,destinations,autoForwardTextDestinationId}, reaffirmHolders (bridge:holder ids), reset. Optional expectedRevision CAS from bridgesGet. Enabling bumps the dormant-grant epoch: pre-existing scoped/script holders are suspended until reaffirmed on the phone.

MCP: [`dikciz_bridges_update`](command-reference.md#dikciz_bridges_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.bridgesUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## callAudio

Read cellular call-audio capability status or request record/speak. Ordinary Android installations return call_audio_unsupported for capture and injection. Microphone and device speech are separate operations.

MCP: [`dikciz_call_audio`](command-reference.md#dikciz_call_audio). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.callAudio` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.callAudio.action.status` | action=status | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.callAudio.action.record` | action=record | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.callAudio.action.speak` | action=speak | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## callControl

Native phone operations: state, place, answer or end. Place requires recipient. Android may restrict operations by role or privilege. accepted never claims a connected call.

MCP: [`dikciz_call_control`](command-reference.md#dikciz_call_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.callControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.callControl.action.state` | action=state | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.callControl.action.place` | action=place | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.callControl.action.answer` | action=answer | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.callControl.action.end` | action=end | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## cameraCapabilities

Read JPEG and recorder sizes, camera frame-rate ranges, digital zoom, exposure range/EV step, sensor orientation and autofocus modes for one camera.

MCP: [`dikciz_camera_capabilities`](command-reference.md#dikciz_camera_capabilities). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.cameraCapabilities` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## cameraCapture

Capture a JPEG with optional quality, orientation, sensor crop zoom, exposure compensation and autofocus controls. Returns written image path and completed Android frame metadata. Read cameraCapabilities first. Android camera access and foreground restrictions apply.

MCP: [`dikciz_camera_capture`](command-reference.md#dikciz_camera_capture). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.cameraCapture` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## cameraList

List Android camera IDs and lens directions without starting capture.

MCP: [`dikciz_camera_list`](command-reference.md#dikciz_camera_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.cameraList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## cameraVideoRecord

Record bounded foreground camera H.264 MP4, optionally with microphone AAC. Returns only after finalization and Android metadata inspection. Shares camera/microphone ownership; incomplete files are removed. No background service or preview. Use jobStart for reconnectable results.

MCP: [`dikciz_camera_video_record`](command-reference.md#dikciz_camera_video_record). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.cameraVideoRecord` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## capabilities

Discover what this build can do, what is blocked and by what, and what the caller may use: build identity, caller grants, feature registry with state/blockedBy/tools, and (owner only) transports, device access, bridges, limits and audit chain head. Scoped callers receive a fail-closed allowlisted view: only their own caller block, features whose tools they can call, and blockers for those features. Explicit command.capabilities grant only; not a base tool.

MCP: [`dikciz_capabilities`](command-reference.md#dikciz_capabilities). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.capabilities` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## chromeGet

Read the native chrome configuration: dockMode (static, recents or frecency), dockCount, pageIndicatorMode (auto, compact, overlay, autoHide or hidden), the ordered chromeShortcuts mini-shortcut row, and usageAccessAvailable for the recents/frecency dock. Returns configuration only, never the dock app list or usage data.

MCP: [`dikciz_chrome_get`](command-reference.md#dikciz_chrome_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.chromeGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## chromeSet

Partially update the native chrome configuration; at least one field is required and omitted fields keep their values. dockMode static hides the native dock row (page dock widgets only), recents shows most recently foregrounded apps, frecency ranks by frequency plus recency; both need Android usage access and exclude Frecency itself. dockCount is 1 to 8. pageIndicatorMode auto is the full rail, compact shrinks it in layout, overlay floats it over the page, autoHide (default) floats it over the page taking no layout space and fades it after page changes, hidden removes it. Both axes use the same mode; a rail appears only when its axis has at least two pages. chromeShortcuts replaces the whole bottom mini-shortcut row (0 to 8 entries; empty hides the row unless page indicators are also hidden, in which case one launcher-control pill stays as a touch path to settings): each entry is {kind:app, component, label?} with a component from dikciz_app_catalogue, or {kind:action, action:appDrawer|pageSearch|assistant|launcherControl, label?}. Saved under launcher.chrome; builds before 0.40.0 preserve but ignore it. Blocked in safe mode.

MCP: [`dikciz_chrome_set`](command-reference.md#dikciz_chrome_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.chromeSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## clipboardGet

Read clipboard text while Android permits the calling app to access it. Background restrictions return available=false.

MCP: [`dikciz_clipboard_get`](command-reference.md#dikciz_clipboard_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.clipboardGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## clipboardSet

Set plain clipboard text through ClipboardManager.

MCP: [`dikciz_clipboard_set`](command-reference.md#dikciz_clipboard_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.clipboardSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configDiff

Diff configuration documents by stable ID (pages/widgets/scripts/automation matched by ID, so moves read as moves). from defaults to current; fromRevision resolves a retained undo pre-image; to defaults to current. fromRevision resolves only pre-images visible to the caller (own entries, or any for the owner); another actor's pre-image reads as not-found. An invalid to document returns valid=false with the validation error instead of throwing. Script/HTML sources diff as hash+line counts unless includeSource and the caller is owner or holds configGet. Explicit command.configDiff grant only; never part of launcher.read.

MCP: [`dikciz_config_diff`](command-reference.md#dikciz_config_diff). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configDiff` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configGet

Read the complete validated Frecency configuration document with its structural configRevision and configFullRevision.

MCP: [`dikciz_config_get`](command-reference.md#dikciz_config_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configReplace

Validate, journal, atomically save, and reload a complete Frecency configuration document. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision is a CAS guard against concurrent edits; allowWithoutUndo (owner only) proceeds when the undo pre-image exceeds the journal cap.

MCP: [`dikciz_config_replace`](command-reference.md#dikciz_config_replace). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configReplace` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configSeed

Validate, journal, atomically save, and reload a complete Frecency configuration document before scripted launcher use. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace.

MCP: [`dikciz_config_seed`](command-reference.md#dikciz_config_seed). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configSeed` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configSyncApply

Apply the remote sync bundle: verify manifest sha256 and staged archive revision, mandatory CAS on expectedLocalRevision and expectedRemoteRevision, confirm=true, then restore with rollback and undo journal. Destination auth/ports/private state are preserved; synced executable config arrives inactive unless activateAutomation=true from the owner. Diverged local state refuses unless force=true from the owner. Explicit grant only.

MCP: [`dikciz_config_sync_apply`](command-reference.md#dikciz_config_sync_apply). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configSyncApply` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configSyncPublish

Publish the current configuration as an encrypted sync bundle plus versioned manifest to the owner-configured target. Mandatory CAS: expectedLocalRevision and expectedRemoteRevision ("none" when no remote manifest exists) from configSyncStatus. Diverged remote state refuses unless force=true from the owner. Bundle is written before the manifest; retention prunes older sync bundles only. Explicit grant only.

MCP: [`dikciz_config_sync_publish`](command-reference.md#dikciz_config_sync_publish). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configSyncPublish` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configSyncStatus

Config sync state: local archive revision (structural configuration plus archived files/app installs), base revision (last published/applied), remote manifest revision/device when readable, and relationship (in_sync, ahead, behind, diverged, unknown_base, no_remote). No automatic merge exists; diverged is a conflict to resolve by publishing or applying with force.

MCP: [`dikciz_config_sync_status`](command-reference.md#dikciz_config_sync_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configSyncStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## configValidate

Dry-run the strict configuration parse and validation used by configReplace, without saving, rendering or activating anything. Returns valid with page/widget/script counts, or a configuration_invalid error. Works in safe mode and while storage access blocks the saved configuration.

MCP: [`dikciz_config_validate`](command-reference.md#dikciz_config_validate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.configValidate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## contentBatch

Apply at most 32 validated writes atomically within one Android provider. Earlier create results may supply allowlisted foreign-key back references. No arbitrary URI or SQL.

MCP: [`dikciz_content_batch`](command-reference.md#dikciz_content_batch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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

MCP: [`dikciz_content_query`](command-reference.md#dikciz_content_query). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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
| `command.contentQuery.resource.sms` | resource=sms | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.callLog` | resource=callLog | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.images` | resource=images | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.audio` | resource=audio | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.contentQuery.resource.videos` | resource=videos | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## contentWrite

Create, update or delete a single Android provider row. Native data status lists writable resources and columns. SMS history stays read-only. Android permissions and provider rules apply.

MCP: [`dikciz_content_write`](command-reference.md#dikciz_content_write). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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

## contextModeActivate

Manually activate a context mode (modeId) or deactivate the active mode (omit modeId or null), restoring the pre-mode profile, theme and mode-set DND (chained switches preserve the original pre-mode composition). Manual activation and manual deactivation both hold for overrideMinutes (default 240, 0 to 1440) against trigger evaluation, so a still-matching trigger cannot immediately reactivate a hand-deactivated mode. dryRun returns the plan, writes nothing and works in safe mode. Optional expectedConfigRevision CAS. The DND portion applies only for the owner, explicit command.dndSet, a pinned owner gesture or the system trigger evaluator, and only when the mode is pinned and notification-policy access is granted; other callers (including launcher.edit.v5 and visual rules) apply profile/theme/dock/quiet and report dnd_not_authorized. Emits contextModeChanged. Blocked in safe mode unless dryRun. Needs explicit command.contextModeActivate or launcher.edit.v5.

MCP: [`dikciz_context_mode_activate`](command-reference.md#dikciz_context_mode_activate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.contextModeActivate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## contextModesGet

Read context modes: id, title, enabled, priority, profile/theme/dock/cardsQuiet/dndFilter/gesture composition, triggers (timeWindow, batteryBelow/Above, charging, wifiConnected, wifiSsid, locationRadius), cooldown/dwell, active mode and activation reason, trigger availability (location and SSID triggers are unavailable in the hardened build: no location permission declared), and whether each mode DND portion is pinned. Bundle holders see trigger kinds only; SSID/location values need owner or explicit command.contextModesGet. Needs explicit command.contextModesGet, launcher.read.v4 or launcher.edit.v5.

MCP: [`dikciz_context_modes_get`](command-reference.md#dikciz_context_modes_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.contextModesGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## contextModesUpdate

Validated partial update: patch {upsert?[{id,title,enabled,priority,profileId?,themeId?,dockMode?,dockCount?,cardsQuiet?,dndFilter?,gestureMappings?,triggers,cooldownMinutes?,dwellMinutes?}], delete?[modeId]}. Deleting the active mode is rejected; deactivate first. Upserting the active mode reapplies its composition in the same revision (removals revert profile/theme/DND); disabling the active mode deactivates it with manual-override protection. DND pinning needs the owner or explicit command.dndSet: an edit.v5 save updates composition but never pins (result dndPinning:not_authorized), and a mode edited directly in the config file loses its DND pin until re-saved with DND authority (profile/dock/quiet still apply, DND reports dnd_not_pinned). Deleting a mode revokes its pins. Introducing a toggleDnd gesture override additionally needs DND authority. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.contextModesUpdate or launcher.edit.v5.

MCP: [`dikciz_context_modes_update`](command-reference.md#dikciz_context_modes_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.contextModesUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## controlPortsGet

Read configured control listener ports, listen address, keepalive and record validity. Non-sensitive: launcher.read.v5. Never returns a file path. Works in safe mode.

MCP: [`dikciz_control_ports_get`](command-reference.md#dikciz_control_ports_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.controlPortsGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## controlPortsSet

Set control listener ports (1024..65535, distinct). Sensitive and owner-only. There is deliberately no listen-address field: the address is phone-only and is preserved, as is keepalive. Listeners restart and existing connections close; reconnect on the new ports.

MCP: [`dikciz_control_ports_set`](command-reference.md#dikciz_control_ports_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.controlPortsSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## controlStatus

Read the complete local command contract, limits, transports, and safe-mode state.

MCP: [`dikciz_control_status`](command-reference.md#dikciz_control_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.controlStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## crashLogs

List crash logs, or read one by name (crash-<epochMillis>-<pid>.log) with head-kept redacted text. No path argument is accepted. diagnostics.read.

MCP: [`dikciz_crash_logs`](command-reference.md#dikciz_crash_logs). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.crashLogs` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppAlert

Show/close a reusable dimmed urgent countdown modal with a notification fallback and cancel button. show needs episodeId, durationMilliseconds, title, detail, cancelLabel, cancelEvent. Optional announcement/finalAnnouncement are spoken via offline TTS, {seconds} is substituted. Cancellation dispatches cancelEvent to this app. Requires enabled notifications and high-priority alert channel. The response reports requested presentation; inspect customAppRead.alert for observed state. Android protected screens may hide overlays.

MCP: [`dikciz_custom_app_alert`](command-reference.md#dikciz_custom_app_alert). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppAlert` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppAlert.action.show` | action=show | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppAlert.action.close` | action=close | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppControl

open starts an app and opens its UI; enable starts it without permission approval; disable stops it and cancels timers and alerts; remove requires confirm=true and deletes only this app's directory; export writes a bounded .dikciz-app.zip; import requires path and confirm=true and installs a new enabled app. Apps inherit Frecency Android access. Export excludes state and runtime files. To copy an app, install its source with a different manifest.id for an independent instance.

MCP: [`dikciz_custom_app_control`](command-reference.md#dikciz_custom_app_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppControl.action.open` | action=open | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppControl.action.enable` | action=enable | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppControl.action.disable` | action=disable | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppControl.action.remove` | action=remove | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppControl.action.export` | action=export | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppControl.action.import` | action=import | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppEvent

Synchronously invoke an enabled app's Lua/JS on_event/onEvent handler. event is a name, payload an object. Returns outcome/status/result and current state. A handler result.error with code/message becomes the canonical command error. Shared budgets apply. Calls serialize with timers and cancellation. interruptRunning=true blocks subsequent effects from an already running handler before this event acquires its execution lock. No automatic retry of effects.

MCP: [`dikciz_custom_app_event`](command-reference.md#dikciz_custom_app_event). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppEvent` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppInstall

Install or replace a complete app bundle after confirm=true. Supply expectedRevision from customAppRead for edits, or an empty string for create only. manifest has version:1,id,title,description,language (lua/javascript), optional commands (legacy metadata), events (event names), optional locationMonitoring boolean. Sources use html/css/javascript/backgroundSource. New apps start enabled and inherit Frecency Android access. Replacing requires no pending timers or alert and preserves data and running/stopped state. All entrypoints share validation.

MCP: [`dikciz_custom_app_install`](command-reference.md#dikciz_custom_app_install). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppInstall` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppRead

Read one app manifest, full HTML/CSS/JS, optional Lua/JS background source, sourceRevision, state, run status and durable timers. Sources live under /sdcard/Dikciz/apps/<appId>. This read can contain private app data and requires an explicit operation grant for scoped remote clients.

MCP: [`dikciz_custom_app_read`](command-reference.md#dikciz_custom_app_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppRuntime

Read native clock/boot identity, Android access, notification/channel availability and app service state. Elapsed time is monotonic within boot. Does not grant access or start effects.

MCP: [`dikciz_custom_app_runtime`](command-reference.md#dikciz_custom_app_runtime). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppRuntime` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppSchedule

Schedule/cancel one durable app timer by timerId, or cancelAll. schedule needs delayMilliseconds (1000..604800000), event and optional payload. Same ID replaces only pending work; a unique generation identifies each delivery. Android can delay alarms. A claimed timer is never automatically replayed after a crash; interrupted/rebooted work needs review. Timer cancellation cannot recall submitted effects. Scheduling starts a visible service with Stop.

MCP: [`dikciz_custom_app_schedule`](command-reference.md#dikciz_custom_app_schedule). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppSchedule` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppSchedule.action.schedule` | action=schedule | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppSchedule.action.cancel` | action=cancel | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppSchedule.action.cancelAll` | action=cancelAll | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppState

Read or atomically replace app state.json. replace requires state. Backends and UI share this state. Script patchState actions merge keys. Use customAppRead for a read-only agent. App bindings default to their own appId and may explicitly address another app.

MCP: [`dikciz_custom_app_state`](command-reference.md#dikciz_custom_app_state). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppState` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppState.action.read` | action=read | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.customAppState.action.replace` | action=replace | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## customAppsList

List installed editable Frecency apps. Follow hasMore; disabled apps cannot execute background code. Apps are independent of Android APKs.

MCP: [`dikciz_custom_apps_list`](command-reference.md#dikciz_custom_apps_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.customAppsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dataProjection

Read one narrow data projection: agenda (calendar instances in the next hours, title/begin/end/allDay/location only), contacts (display name, starred, hasPhone only; never numbers or emails), frecency (ranked labels and components, hidden apps excluded, no counts or scores), notifications (the policy-filtered important projection, no action tokens), device (battery/charging/storage/network) or clock (time, timezone, next alarm). Agenda/contacts need the Android read permission plus phone enrolment and degrade to state=unavailable with a reason. Placed widgets need a per-widget consent for this exact kind and source; other actors need the explicit command.dataProjection.kind.<kind> grant. No bundle includes projections.

MCP: [`dikciz_data_projection`](command-reference.md#dikciz_data_projection). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dataProjection` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.agenda` | kind=agenda | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.contacts` | kind=contacts | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.frecency` | kind=frecency | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.notifications` | kind=notifications | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.device` | kind=device | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.dataProjection.kind.clock` | kind=clock | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dataSurfaceGet

Read data-surface state: per-domain content enrolments (calendar/contacts/sms/callLog/media, read and write, with Android permission declared/granted state), per-widget projection consents, file-index configuration and index summary, and sensor-trigger definitions. Owner-only and non-delegable: explicit command.dataSurfaceGet grants are inert. Works in safe mode.

MCP: [`dikciz_data_surface_get`](command-reference.md#dikciz_data_surface_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dataSurfaceGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dataSurfaceUpdate

Update data-surface state. Owner-only. Enrolments, widget consents, file-index enablement/roots and reset are phone-only (owner UI) and refused for owner tokens; sensor-trigger definitions and file-index maximumFiles/extensions may be owner-token authored. patch fields: reset, enrolments[{domain,read,write}], widgetConsents[{widgetAddress,kind,enabled}] (the source hash is captured on the phone from the current widget, never supplied), fileIndex{enabled,roots,maximumFiles,extensions}, sensorTriggers[{id,kind,enabled,mode,enterThreshold,exitThreshold,minimumIntervalMilliseconds}] (full replacement list). Optional expectedRevision CAS from dataSurfaceGet. Disabling the file index destroys the stored index.

MCP: [`dikciz_data_surface_update`](command-reference.md#dikciz_data_surface_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dataSurfaceUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceConnectionClose

Close a retained device connection and release claimed hardware. Completed effects remain.

MCP: [`dikciz_device_connection_close`](command-reference.md#dikciz_device_connection_close). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceConnectionClose` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceConnectionExchange

One serialized operation on a retained connection. RFCOMM writes optional dataBase64 and reads at most readBytes; a chunk is not a complete message. USB action control/bulk/interrupt uses the claimed interface. NFC action transceive/readNdef/writeNdef. GATT action discover/read/write/subscribe/unsubscribe/notifications, with exact service/characteristic UUIDs. Timeout closes the connection; accepted writes can be partial. All exchange actions are mutating for access control.

MCP: [`dikciz_device_connection_exchange`](command-reference.md#dikciz_device_connection_exchange). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceConnectionExchange` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.control` | action=control | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.bulk` | action=bulk | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.interrupt` | action=interrupt | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.transceive` | action=transceive | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.readNdef` | action=readNdef | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.writeNdef` | action=writeNdef | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.discover` | action=discover | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.read` | action=read | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.write` | action=write | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.subscribe` | action=subscribe | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.unsubscribe` | action=unsubscribe | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionExchange.action.notifications` | action=notifications | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceConnectionOpen

Open a retained rfcomm, gatt, usb or nfc connection for multiple commands. At most eight active; default lifetime five minutes, configurable up to one hour. Process death closes hardware. Bluetooth uses address and serviceUuid for rfcomm; USB requires deviceId and owner-granted access; NFC requires foreground and a presented tag. No payment interpretation or automatic retries.

MCP: [`dikciz_device_connection_open`](command-reference.md#dikciz_device_connection_open). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceConnectionOpen` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm` | kind=rfcomm | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt` | kind=gatt | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb` | kind=usb | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc` | kind=nfc | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.IsoDep` | technology=IsoDep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.NfcA` | technology=NfcA | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.NfcB` | technology=NfcB | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.NfcF` | technology=NfcF | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.NfcV` | technology=NfcV | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.Ndef` | technology=Ndef | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.MifareClassic` | technology=MifareClassic | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.technology.MifareUltralight` | technology=MifareUltralight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.IsoDep` | kind=rfcomm, technology=IsoDep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.NfcA` | kind=rfcomm, technology=NfcA | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.NfcB` | kind=rfcomm, technology=NfcB | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.NfcF` | kind=rfcomm, technology=NfcF | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.NfcV` | kind=rfcomm, technology=NfcV | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.Ndef` | kind=rfcomm, technology=Ndef | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.MifareClassic` | kind=rfcomm, technology=MifareClassic | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.rfcomm.technology.MifareUltralight` | kind=rfcomm, technology=MifareUltralight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.IsoDep` | kind=gatt, technology=IsoDep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.NfcA` | kind=gatt, technology=NfcA | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.NfcB` | kind=gatt, technology=NfcB | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.NfcF` | kind=gatt, technology=NfcF | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.NfcV` | kind=gatt, technology=NfcV | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.Ndef` | kind=gatt, technology=Ndef | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.MifareClassic` | kind=gatt, technology=MifareClassic | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.gatt.technology.MifareUltralight` | kind=gatt, technology=MifareUltralight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.IsoDep` | kind=usb, technology=IsoDep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.NfcA` | kind=usb, technology=NfcA | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.NfcB` | kind=usb, technology=NfcB | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.NfcF` | kind=usb, technology=NfcF | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.NfcV` | kind=usb, technology=NfcV | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.Ndef` | kind=usb, technology=Ndef | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.MifareClassic` | kind=usb, technology=MifareClassic | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.usb.technology.MifareUltralight` | kind=usb, technology=MifareUltralight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.IsoDep` | kind=nfc, technology=IsoDep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.NfcA` | kind=nfc, technology=NfcA | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.NfcB` | kind=nfc, technology=NfcB | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.NfcF` | kind=nfc, technology=NfcF | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.NfcV` | kind=nfc, technology=NfcV | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.Ndef` | kind=nfc, technology=Ndef | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.MifareClassic` | kind=nfc, technology=MifareClassic | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.deviceConnectionOpen.kind.nfc.technology.MifareUltralight` | kind=nfc, technology=MifareUltralight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceConnectionRead

Read connection lifecycle metadata without opening or transferring data.

MCP: [`dikciz_device_connection_read`](command-reference.md#dikciz_device_connection_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceConnectionRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceConnectionsList

Read a paginated list of retained connection metadata. Inactive entries expire after five minutes.

MCP: [`dikciz_device_connections_list`](command-reference.md#dikciz_device_connections_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceConnectionsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceInfo

Read the running package, version, process and launcher instance, plus Android device information.

MCP: [`dikciz_device_info`](command-reference.md#dikciz_device_info). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceInfo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## deviceState

Read screen, battery, charging, audio, network, RAM, storage, CPU samples and bounded sensor inventory. System CPU may be unavailable under Android restrictions; sensor inventory does not claim live readings.

MCP: [`dikciz_device_state`](command-reference.md#dikciz_device_state). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.deviceState` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## diagnostics

Read local control-plane diagnostics.

MCP: [`dikciz_diagnostics`](command-reference.md#dikciz_diagnostics). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.diagnostics` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## diagnosticsBundle

One redacted diagnostics bundle (256 KiB hard cap): status, listener and tsnet projections, launcher log tail, newest crash log, script logs. Components the caller may not read are omitted explicitly, never silently included. Never contains the config document, tokens, screenshots, file contents, absolute paths or the tsnet auth URL. diagnostics.read; not safe-mode allowed.

MCP: [`dikciz_diagnostics_bundle`](command-reference.md#dikciz_diagnostics_bundle). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.diagnosticsBundle` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## displayScreenshot

Capture the visible Android display, including other apps, through owner-enabled Accessibility on Android 11+. Secure windows and system rate limits still apply.

MCP: [`dikciz_display_screenshot`](command-reference.md#dikciz_display_screenshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.displayScreenshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dndGet

Read the Do Not Disturb interruption filter (all, priority, none, alarms), whether notification-policy access is granted, whether DND can be set, and the Settings recovery action when access is ungranted. ACCESS_NOTIFICATION_POLICY is special access: owner-granted and revocable in Android Settings, default ungranted, and it grants no notification content access. Needs explicit command.dndGet or device.read.v2.

MCP: [`dikciz_dnd_get`](command-reference.md#dikciz_dnd_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dndGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## dndSet

Set the Do Not Disturb interruption filter (all, priority, none, alarms). Requires owner-granted notification-policy access; without it the result is permission_required with the Settings recovery action and nothing changes. Outcomes: applied (verified by re-read), requested, permission_required, unavailable. Explicit command.dndSet grant only; no bundle includes it. Blocked in safe mode.

MCP: [`dikciz_dnd_set`](command-reference.md#dikciz_dnd_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.dndSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## documentScan

Create cleaned JPEG pages and an image PDF from 1..20 accessible images. Optional normalized clockwise corners correct perspective; absent corners retain the full image. This does not claim automatic edge detection or a searchable PDF text layer. Use imageRecognize on the returned pages for OCR. Output is saved in app capture storage; no image upload.

MCP: [`dikciz_document_scan`](command-reference.md#dikciz_document_scan). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.documentScan` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumerAck

Persist your actor-namespaced named consumer cursor after successful handling. Cursor must not move backwards or beyond the last dispatched event. Does not run actions. Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.

MCP: [`dikciz_event_consumer_ack`](command-reference.md#dikciz_event_consumer_ack). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumerAck` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumerForget

Delete one of your actor-namespaced consumers' acknowledgements. A subsequent read starts at zero and may report an expired history gap. Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.

MCP: [`dikciz_event_consumer_forget`](command-reference.md#dikciz_event_consumer_forget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumerForget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumerRead

Read durable events after a named consumer's last acknowledged cursor. Reading never acknowledges. Consumers are actor-namespaced for every non-owner. Feed types are filtered by grant epoch: legacy events.read/explicit/commandAudit holders never receive T2 change-feed types, events.read.v2/commandChangeFeed alone sees only journal-always metadata, both epochs see the full journal. Inspect historyGap before continuing.

MCP: [`dikciz_event_consumer_read`](command-reference.md#dikciz_event_consumer_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumerRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventConsumersList

List your actor-namespaced durable named event consumer cursors (owner sees all). Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.

MCP: [`dikciz_event_consumers_list`](command-reference.md#dikciz_event_consumers_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventConsumersList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventJournalConfigure

Adjust durable replay count, byte and age limits. Defaults are 2048 events, 8 MiB and 60 minutes. Lower limits immediately evict old history; limits persist across process death. Does not change native sensor/location subscriptions.

MCP: [`dikciz_event_journal_configure`](command-reference.md#dikciz_event_journal_configure). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventJournalConfigure` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventJournalRead

Replay actual automation events after cursor in the required journalId epoch, filtered by grant epoch (legacy holders never receive T2 change-feed types; change-feed-only holders see journal-always metadata only). Optional exact eventTypes filters, bounded long polling and pagination work across every ordinary binding. Known content fields and location coordinates are stripped recursively before journaling. Inspect historyGap/lostEvents and per-event omitted markers. Current Android source access is rechecked before returning retained payloads.

MCP: [`dikciz_event_journal_read`](command-reference.md#dikciz_event_journal_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventJournalRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## eventJournalStatus

Read durable automation-event replay epoch, cursors, retention and memory limits. Reading does not activate native subscriptions.

MCP: [`dikciz_event_journal_status`](command-reference.md#dikciz_event_journal_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.eventJournalStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileIndexRebuild

Rebuild the metadata-only file index from the enrolled roots: bounded walk (maximumFiles, depth 12, visited and time caps, truncation reported), symlinks never followed, hidden entries skipped, the Frecency config tree and protected private roots pruned on canonical paths. Explicit command.fileIndexRebuild grant only; no bundle includes rebuild. Search the result with dikciz_search_query collection=files (files.read.v2).

MCP: [`dikciz_file_index_rebuild`](command-reference.md#dikciz_file_index_rebuild). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileIndexRebuild` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileIndexStatus

Read file-index status: enabled, enrolled roots with per-root state/counts, indexed entry count, build time, staleness and truncation. Metadata only; the index never stores file contents. Needs files.read.v2 or the explicit command.fileIndexStatus grant. Works in safe mode.

MCP: [`dikciz_file_index_status`](command-reference.md#dikciz_file_index_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileIndexStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileList

List one directory page in filesystem enumeration order. Follow hasMore with offset plus the returned item count; directory changes can alter enumeration order.

MCP: [`dikciz_file_list`](command-reference.md#dikciz_file_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileManage

Stat, copy one regular file, move without overwrite, explicitly delete, or search accessible files by literal name substring. Recursive deletion is preflighted, bounded and refuses symlinks and credential ancestors. Search does not follow symlinks. Android filesystem access applies.

MCP: [`dikciz_file_manage`](command-reference.md#dikciz_file_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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

MCP: [`dikciz_file_mkdir`](command-reference.md#dikciz_file_mkdir). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileMkdir` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileRead

Read a bounded binary file chunk as base64. Follow nextOffset until eof is true.

MCP: [`dikciz_file_read`](command-reference.md#dikciz_file_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## fileWrite

Create or explicitly overwrite a file at offset zero, or append a chunk only when offset equals its current size. Writing bytes does not directly execute them; changing watched script, app or configuration files can trigger reload and effects.

MCP: [`dikciz_file_write`](command-reference.md#dikciz_file_write). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.fileWrite` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## find

Find one node by its stable semantic ID.

MCP: [`dikciz_find`](command-reference.md#dikciz_find). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.find` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## frecencyExplain

Ranked launchable apps with the per-app score breakdown: score, rank, and components (launches, decayedLaunches, daysSinceLastUsed, foregroundMinutes, searchSelections, notifications, freqScore, recencyScore, fgScore, searchScore, notificationScore, boost, pinned, excluded, hidden). Launch counts derive from activity-resumed usage events over the configured window; without usage access scores fall back to pins/boosts/label with usageAvailable false. Eligible apps rank first (pins, then score); excluded apps follow, flagged. Optional query filters label/package. Non-owner daysSinceLastUsed/foregroundMinutes are whole units and scores are rounded to two decimals. Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.frecencyExplain or apps.read.v3.

MCP: [`dikciz_frecency_explain`](command-reference.md#dikciz_frecency_explain). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.frecencyExplain` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## frecencyGet

Read the effective frecency configuration with defaults merged: weights (frequency, recency, foreground, search, notification), halfLifeDays, windowDays, pins (components, always first), boosts (package multipliers), exclusions (never on the frequent surface) and hidden (packages hidden from drawer, search, dock, group previews and catalogue), plus usageAvailable and signal availability. Pins/hidden are sensitive: needs explicit command.frecencyGet, launcher.read.v3 or launcher.edit.v4; launcher.read/v2 do not include it.

MCP: [`dikciz_frecency_get`](command-reference.md#dikciz_frecency_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.frecencyGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## frecencyUpdate

Validated partial update of the frecency configuration; patch fields replace, absent fields keep, weights merge per-key. Bounds: weights 0..10, halfLifeDays 0.25..90, windowDays 1..90, pins at most 64 components/packages, boosts at most 256 packages at 0..10, exclusions/hidden at most 512 packages. Unknown packages are allowed and flagged in unknownPackages (apps get installed later). Journaled for undo. Hide is presentation, not access control: hidden apps stay launchable by explicit component. Needs explicit command.frecencyUpdate or launcher.edit.v4. Blocked in safe mode.

MCP: [`dikciz_frecency_update`](command-reference.md#dikciz_frecency_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.frecencyUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## geocode

Forward/reverse geocode through the installed Android provider with a bounded wait. The provider may send query/coordinates to its network service. Explicit failure when unavailable. Android 13+.

MCP: [`dikciz_geocode`](command-reference.md#dikciz_geocode). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.geocode` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.geocode.action.forward` | action=forward | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.geocode.action.reverse` | action=reverse | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## geofenceDelete

Remove one saved geofence and stop its future event delivery.

MCP: [`dikciz_geofence_delete`](command-reference.md#dikciz_geofence_delete). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.geofenceDelete` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## geofenceSave

Create/update one real-location geofence. Disabled by default. Enabled monitoring uses a visible foreground service. Emits geofence.enter, geofence.exit and optional geofence.dwell custom events. Accuracy and hysteresis suppress uncertain crossings. Open Frecency to enable.

MCP: [`dikciz_geofence_save`](command-reference.md#dikciz_geofence_save). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.geofenceSave` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## geofencesList

Read saved geofence states and observed distances, with pagination.

MCP: [`dikciz_geofences_list`](command-reference.md#dikciz_geofences_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.geofencesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## gesturesGet

Read effective home gesture mappings (base, active profile override, active context-mode override) for swipeUp, swipeDown, swipeLeft, swipeRight, doubleTapEmpty, longPressEmpty, twoFingerSwipeUp and twoFingerSwipeDown. Actions: none, openDrawer, openSearch, selectPage, switchProfile, launchApp, toggleDnd (fires only when the mapping was pinned by a DND-authorized save; config-file/backup mappings are inert), runScript (activation-pinned scripts only, revalidated at fire time), activateContextMode. Horizontal swipes yield to paging unless at the edge page or edgeOnly is false. Gestures never fire over the dock, agent cards, chrome, widgets (except legacy bottom-zone swipeUp), dialogs, the drawer, keyguard, editing or safe mode. Needs explicit command.gesturesGet, launcher.read.v4 or launcher.edit.v5.

MCP: [`dikciz_gestures_get`](command-reference.md#dikciz_gestures_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.gesturesGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## gesturesUpdate

Validated partial update: patch {mappings?{<gesture>:{kind,pageId?,profileId?,component?,scriptId?,modeId?,edgeOnly?} or null to clear}}. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.gesturesUpdate or launcher.edit.v5; introducing or changing a toggleDnd mapping additionally needs the owner or explicit command.dndSet (launcher.edit.v5 alone is denied).

MCP: [`dikciz_gestures_update`](command-reference.md#dikciz_gestures_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.gesturesUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## gnssStatus

Observe one GNSS satellite-status callback during a bounded window. Does not start GPS or invent a fix. Requires fine location; no status is explicit. Registrations are removed after the request.

MCP: [`dikciz_gnss_status`](command-reference.md#dikciz_gnss_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.gnssStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## gridSet

Replace the page grid used by every page. Reflow widget rectangles to fit, relocate collisions and remove overflow items in saved order. Return the saved grid and evictedWidgets with pageId/id records. Evicting app shortcuts leaves their apps installed.

MCP: [`dikciz_grid_set`](command-reference.md#dikciz_grid_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.gridSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## healthPermissionsRequest

Ask the owner to review exact Health Connect record permissions. access is read/write/readWrite. Optional history/background access is separate. No silent grants or automatic retry.

MCP: [`dikciz_health_permissions_request`](command-reference.md#dikciz_health_permissions_request). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.healthPermissionsRequest` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthPermissionsRequest.access.read` | access=read | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthPermissionsRequest.access.write` | access=write | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthPermissionsRequest.access.readWrite` | access=readWrite | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## healthRecordsAggregate

Read the provider's supported aggregate metrics, avoiding duplicate cumulative raw-source counting. Units match the catalogue. Null means no contributing records.

MCP: [`dikciz_health_records_aggregate`](command-reference.md#dikciz_health_records_aggregate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.healthRecordsAggregate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.steps` | kind=steps | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.distance` | kind=distance | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.activeCalories` | kind=activeCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.totalCalories` | kind=totalCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.heartRate` | kind=heartRate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.sleep` | kind=sleep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.exercise` | kind=exercise | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.weight` | kind=weight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.height` | kind=height | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.hydration` | kind=hydration | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.bodyFat` | kind=bodyFat | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.bodyTemperature` | kind=bodyTemperature | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.bloodPressure` | kind=bloodPressure | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.bloodGlucose` | kind=bloodGlucose | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.oxygenSaturation` | kind=oxygenSaturation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsAggregate.kind.floors` | kind=floors | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## healthRecordsCatalogue

Discover 16 supported Health Connect record kinds, canonical value units, aggregate metric names, provider availability and exact read/write grants.

MCP: [`dikciz_health_records_catalogue`](command-reference.md#dikciz_health_records_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.healthRecordsCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## healthRecordsDelete

Delete only the exact selected record IDs that Health Connect allows this app to delete. Never deletes all history. Requires confirm=true.

MCP: [`dikciz_health_records_delete`](command-reference.md#dikciz_health_records_delete). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.healthRecordsDelete` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.steps` | kind=steps | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.distance` | kind=distance | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.activeCalories` | kind=activeCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.totalCalories` | kind=totalCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.heartRate` | kind=heartRate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.sleep` | kind=sleep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.exercise` | kind=exercise | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.weight` | kind=weight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.height` | kind=height | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.hydration` | kind=hydration | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.bodyFat` | kind=bodyFat | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.bodyTemperature` | kind=bodyTemperature | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.bloodPressure` | kind=bloodPressure | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.bloodGlucose` | kind=bloodGlucose | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.oxygenSaturation` | kind=oxygenSaturation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsDelete.kind.floors` | kind=floors | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## healthRecordsRead

Read one bounded page of a Health Connect kind in an epoch-millisecond range of at most 366 days. Follow nextPageToken. Android history/background access restrictions apply. Missing grants return a targeted healthPermissionsRequest recovery.

MCP: [`dikciz_health_records_read`](command-reference.md#dikciz_health_records_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.healthRecordsRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.steps` | kind=steps | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.distance` | kind=distance | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.activeCalories` | kind=activeCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.totalCalories` | kind=totalCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.heartRate` | kind=heartRate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.sleep` | kind=sleep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.exercise` | kind=exercise | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.weight` | kind=weight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.height` | kind=height | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.hydration` | kind=hydration | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.bodyFat` | kind=bodyFat | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.bodyTemperature` | kind=bodyTemperature | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.bloodPressure` | kind=bloodPressure | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.bloodGlucose` | kind=bloodGlucose | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.oxygenSaturation` | kind=oxygenSaturation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsRead.kind.floors` | kind=floors | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## healthRecordsWrite

Insert/upsert 1..50 manually entered records of one kind. Every record requires stable clientRecordId, values, and either timeMilliseconds or start/endTimeMilliseconds according to the catalogue. Optional nonnegative clientRecordVersion controls replacement. UTC offsets are used. Only this app's origin is written. Heart-rate samples use timeMilliseconds/beatsPerMinute; sleep stages use start/endTimeMilliseconds/stage.

MCP: [`dikciz_health_records_write`](command-reference.md#dikciz_health_records_write). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.healthRecordsWrite` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.steps` | kind=steps | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.distance` | kind=distance | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.activeCalories` | kind=activeCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.totalCalories` | kind=totalCalories | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.heartRate` | kind=heartRate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.sleep` | kind=sleep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.exercise` | kind=exercise | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.weight` | kind=weight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.height` | kind=height | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.hydration` | kind=hydration | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.bodyFat` | kind=bodyFat | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.bodyTemperature` | kind=bodyTemperature | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.bloodPressure` | kind=bloodPressure | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.bloodGlucose` | kind=bloodGlucose | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.oxygenSaturation` | kind=oxygenSaturation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.healthRecordsWrite.kind.floors` | kind=floors | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## homeGet

Read pages keyed by home alias, stable page ID, and H/V address, with each page's widget map.

MCP: [`dikciz_home_get`](command-reference.md#dikciz_home_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.homeGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## htmlWidgetRendererCrash

Crash one rendered HTML widget through Android's documented WebView test URL, then report the normal renderer-loss recovery through local logs.

MCP: [`dikciz_html_widget_renderer_crash`](command-reference.md#dikciz_html_widget_renderer_crash). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.htmlWidgetRendererCrash` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## imageRecognize

Read text, barcodes or both from an accessible image using bundled on-device models. Latin text recognition; barcode formats are reported as ML Kit constants. No image upload, link opening or instruction execution. Bounds refer to the processed rotated image. Unsupported/oversized inputs fail explicitly.

MCP: [`dikciz_image_recognize`](command-reference.md#dikciz_image_recognize). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.imageRecognize` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.imageRecognize.mode.text` | mode=text | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.imageRecognize.mode.barcodes` | mode=barcodes | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.imageRecognize.mode.both` | mode=both | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## imageStreamForget

Discard one finished visual stream and its retained images. Stop active capture first.

MCP: [`dikciz_image_stream_forget`](command-reference.md#dikciz_image_stream_forget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.imageStreamForget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## imageStreamRead

Read complete bounded JPEG frames by exclusive cursor, with replay loss and actual terminal/hardware-cleanup state. No capture is started. Frames stay in process memory for five minutes after completion. Actor-bound (starter or owner only); retained display frames recheck the accessibility second gate. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_image_stream_read`](command-reference.md#dikciz_image_stream_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.imageStreamRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## imageStreamStart

Start bounded camera JPEG preview or Accessibility display frames with an owner Stop notification. Requires source camera/display and foreground startup. A persistent camera session is reused; display follows Android screenshot limits and secure-window restrictions, and needs the phone-only accessibility second gate. Streams are actor-bound: only the starter or owner may read/stop/forget them. Poll imageStreamRead for actual frames/errors. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_image_stream_start`](command-reference.md#dikciz_image_stream_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.imageStreamStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.imageStreamStart.source.camera` | source=camera | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.imageStreamStart.source.display` | source=display | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## imageStreamStop

Stop one live visual stream, close its camera session and read hardwareReleaseConfirmed. Completed frames remain until forgotten or retention expiry.

MCP: [`dikciz_image_stream_stop`](command-reference.md#dikciz_image_stream_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.imageStreamStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## imageStreamsList

List your retained visual stream metadata without frame payloads (owner sees all).

MCP: [`dikciz_image_streams_list`](command-reference.md#dikciz_image_streams_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.imageStreamsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## intent

Dispatch an Android activity or broadcast intent using the launcher app's permissions.

MCP: [`dikciz_intent`](command-reference.md#dikciz_intent). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.intent` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## intentCatalogue

Read-only intent catalogue as data: exported activities, deep-link intent filters (bounded resolution probes) or launcher shortcuts, optionally for one packageName, with query filter and paging. Discovery only; launching arbitrary exported activities is not granted by this tool. Package visibility is PackageManager-filtered (no QUERY_ALL_PACKAGES). Explicit command.intentCatalogue grant or apps.read.v2 only; apps.read is unchanged.

MCP: [`dikciz_intent_catalogue`](command-reference.md#dikciz_intent_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.intentCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## intentTyped

Send one explicit-component intent with typed extras (string/number/boolean/string-array, bounded). Owner-equivalent power: explicit command.intentTyped grant only, no bundle, denied to placed content; existing command.intent holders gain nothing. Flags are a closed allowlist (newTask, clearTop, singleTop); URI permission grants are never forwarded; components in Frecency's own package are refused; the target component must be exported.

MCP: [`dikciz_intent_typed`](command-reference.md#dikciz_intent_typed). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.intentTyped` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.intentTyped.kind.activity` | kind=activity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.intentTyped.kind.broadcast` | kind=broadcast | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobCancel

Cancel queued work or request interruption of running work. Cancellation never rolls back side effects or guarantees that Android stopped an operation. Read jobStatus for the final outcome.

MCP: [`dikciz_job_cancel`](command-reference.md#dikciz_job_cancel). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobCancel` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobStart

Persist and run one ordinary Frecency command asynchronously. Required idempotencyKey prevents duplicate submissions. Results survive disconnect and process death; interrupted work is never replayed automatically. Poll jobStatus for the original complete response including permission recovery. Jobs cannot start other jobs or change remote authentication.

MCP: [`dikciz_job_start`](command-reference.md#dikciz_job_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobStatus

Read persisted job state and its full original command response. interrupted means outcome unknown after process loss. No automatic retry.

MCP: [`dikciz_job_status`](command-reference.md#dikciz_job_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## jobsList

List retained job metadata newest first. Includes queued/running/completed/failed/cancelled/interrupted state and cancellation requests; results are read separately with jobStatus.

MCP: [`dikciz_jobs_list`](command-reference.md#dikciz_jobs_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.jobsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## journeyControl

Start a visible location recording or stop an exact journey ID. One recording, 64 saved journeys and 10000 points per journey. Starting requires location and notifications. Route history persists; it never messages contacts.

MCP: [`dikciz_journey_control`](command-reference.md#dikciz_journey_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.journeyControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.journeyControl.action.start` | action=start | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.journeyControl.action.stop` | action=stop | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## journeyDelete

Delete a stopped journey and its route points. Requires confirm=true.

MCP: [`dikciz_journey_delete`](command-reference.md#dikciz_journey_delete). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.journeyDelete` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## journeyRead

Read a bounded ordered page of real recorded route points and accuracy. Follow hasMore. No missing location is invented.

MCP: [`dikciz_journey_read`](command-reference.md#dikciz_journey_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.journeyRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## journeysList

Read paginated recorded journeys and interruption state.

MCP: [`dikciz_journeys_list`](command-reference.md#dikciz_journeys_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.journeysList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## keepAwake

Hold a bounded keep-awake lease (max 1800 seconds, per-actor cap, visible notification, auto-expire, cleared on restart). Pass leaseId to renew your own lease. Explicit command.keepAwake grant only.

MCP: [`dikciz_keep_awake`](command-reference.md#dikciz_keep_awake). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.keepAwake` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## keepAwakeRelease

Release one of your keep-awake leases early. Explicit command.keepAwakeRelease grant only.

MCP: [`dikciz_keep_awake_release`](command-reference.md#dikciz_keep_awake_release). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.keepAwakeRelease` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launchApp

Launch an explicit app widget by semantic ID.

MCP: [`dikciz_launch_app`](command-reference.md#dikciz_launch_app). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launchApp` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launcherCatalogue

Read widget-library template packages (packageId, title, description, defaultSpan, heightMode), addable widget types, themes with the selected theme and its clean/modified/missing state, bundled/system/local font IDs and files, wallpaper files, and page/widget/title limits. Template source is not included; instantiate with dikciz_add_widget packageId.

MCP: [`dikciz_launcher_catalogue`](command-reference.md#dikciz_launcher_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launcherCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launcherHandoff

Acknowledge, release listener ownership and launch an installed Frecency release/debug package. Same-package requests do nothing. Verify the target after reconnecting; failed startup retries the original listener configuration.

MCP: [`dikciz_launcher_handoff`](command-reference.md#dikciz_launcher_handoff). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launcherHandoff` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## launcherLogsTail

Tail launcher logs, newest first, parsed and redacted at read time (auth URLs, signed-URL parameters, emails, phone numbers, tskey/JWT/bearer values and absolute paths are stripped). diagnostics.read. Filters: minLevel debug|info|warn|error, component exact, eventContains substring, since ISO instant.

MCP: [`dikciz_launcher_logs_tail`](command-reference.md#dikciz_launcher_logs_tail). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.launcherLogsTail` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## layoutApply

Apply 1 to 64 layout operations (pageCreate/pageDelete/pageRename/pageMove/pageLock/setHomePage, widgetAdd html/appGroup/scriptDashboard, widgetDelete/widgetPatch/widgetMove/widgetResize, gridSet, themeApply, selectPage) as one atomic save: in-memory transform, strict whole-result validation, mandatory expectedConfigRevision CAS (mismatch returns config_revision_conflict and saves nothing), one undo entry. dryRun returns the redacted diff against the CAS base and writes nothing. Any invalid operation saves nothing and names its index. Provider-widget add is excluded (owner bind approval is not atomic). Each operation is re-checked against its own command grant; needs explicit command.layoutApply or launcher.edit.v3.

MCP: [`dikciz_layout_apply`](command-reference.md#dikciz_layout_apply). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.layoutApply` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## lifecycleGet

Owner-only lifecycle administration read: update source, backup target/schedule, heartbeat, watch packages, token policy, sync record, dormant epoch and suspended holders, with revision CAS value. Secrets are reported as configured booleans only; no credential, passphrase or wrapped value is returned. Explicit grants are inert.

MCP: [`dikciz_lifecycle_get`](command-reference.md#dikciz_lifecycle_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.lifecycleGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## lifecycleStatus

Lifecycle health: listener state, watchdog last check/restarts/degraded, config/journal state, update-check record, backup schedule last/next run, sync relationship summary and token expiry counts. Scoped callers see configured booleans and states, never target paths, URLs or credentials. Needs lifecycle.read or explicit grant.

MCP: [`dikciz_lifecycle_status`](command-reference.md#dikciz_lifecycle_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.lifecycleStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## lifecycleUpdate

Owner-only lifecycle administration (sensitive admin; owner token allowed). updateSource, backupTarget (folder under shared storage outside the config tree, or https base URL with optional username/password), backupPassphrase (Keystore-wrapped opt-in for scheduled backups; empty string clears), backupSchedule, heartbeat (https URL + token), watchPackages and tokenPolicy are admin; reaffirmHolders and reset are phone-only enrolment acts. Material configuration bumps the dormant epoch: pre-existing scoped/script lifecycle holders suspend until phone reaffirmation. expectedRevision CAS from lifecycleGet. No credential is stored in config; passwords/tokens/passphrases are Keystore-wrapped in private state and never returned.

MCP: [`dikciz_lifecycle_update`](command-reference.md#dikciz_lifecycle_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.lifecycleUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## limitsGet

Read launcher resource limits with the config revision. launcher.read.v5. Works in safe mode.

MCP: [`dikciz_limits_get`](command-reference.md#dikciz_limits_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.limitsGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## limitsSet

Update launcher resource limits. Sensitive and owner-only: explicit grants are inert for scoped tokens. fields: maxConfigBytes, maxComponentCharacters, maxHtmlWidgetDocumentBytes, maxHtmlWidgetsPerPage, maxIdentifierCharacters, maxPages, maxTextCharacters, maxTitleCharacters, maxWidgetsPerPage. Whole-config validation applies, so existing content must still fit. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`dikciz_limits_set`](command-reference.md#dikciz_limits_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.limitsSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerHeal

Manually rebind both control listeners to the configured address/ports (never widening the bind, auth interlock unchanged) and return listener health. The watchdog already heals automatically with bounded backoff and a crash-loop degraded state; this is the explicit retry. Explicit grant only.

MCP: [`dikciz_listener_heal`](command-reference.md#dikciz_listener_heal). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerHeal` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerKeepaliveGet

Read whether the foreground-service keepalive that holds Frecency at foreground importance for the MCP and WebSocket listeners is enabled, whether it is running, and whether the listeners themselves are up. The keepalive only protects the process; the listeners live in the home activity.

MCP: [`dikciz_listener_keepalive_get`](command-reference.md#dikciz_listener_keepalive_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerKeepaliveGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerKeepaliveSet

Enable or disable the foreground-service keepalive (ongoing notification) that keeps the MCP and WebSocket listeners reachable while other apps are foreground. Disabling stops the service immediately and persists; Android may then kill the listeners until Home is reopened. Enabling starts it while the listeners are up. Also available in control settings and from the notification Stop action.

MCP: [`dikciz_listener_keepalive_set`](command-reference.md#dikciz_listener_keepalive_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerKeepaliveSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## listenerStatus

Control listener status: configured vs applied vs live accepting per plane (websocket/mcp/http), bind refusal for non-loopback, keepalive, watchdog and remote-auth booleans. No file paths. diagnostics.read; works in safe mode.

MCP: [`dikciz_listener_status`](command-reference.md#dikciz_listener_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.listenerStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## locationGet

Read a recent permitted location or wait for a bounded new fix. Returns age, accuracy and source. timeoutMilliseconds=0 reads cache only; unavailable is explicit.

MCP: [`dikciz_location_get`](command-reference.md#dikciz_location_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.locationGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## loggingGet

Read launcher logging configuration (level, retention, size cap, script-error notification policy) with the config revision. launcher.read.v5. Works in safe mode.

MCP: [`dikciz_logging_get`](command-reference.md#dikciz_logging_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.loggingGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## loggingSet

Update launcher logging configuration. launcher.edit.v6. fields: level debug|info|warn|error, retentionDays 1..90, maxTotalBytes 65536..134217728, notifyOnScriptError, scriptErrorNotificationMinimumIntervalMilliseconds 10000..3600000. Hard caps are enforced server-side. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`dikciz_logging_set`](command-reference.md#dikciz_logging_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.loggingSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## longPress

Long press one semantic ID.

MCP: [`dikciz_long_press`](command-reference.md#dikciz_long_press). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.longPress` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## mediaControl

Control one media session (play, pause, playPause, skipNext, skipPrevious, seekTo) for a media-allowed app. Explicit per-command selector grant only; media.read does not include control. Requires Android listener access, the phone-only notification gate and the app in mediaAllowedApps.

MCP: [`dikciz_media_control`](command-reference.md#dikciz_media_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.mediaControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.mediaControl.command.play` | command=play | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.mediaControl.command.pause` | command=pause | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.mediaControl.command.playPause` | command=playPause | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.mediaControl.command.skipNext` | command=skipNext | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.mediaControl.command.skipPrevious` | command=skipPrevious | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.mediaControl.command.seekTo` | command=seekTo | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## mediaSessionsList

Read current media sessions, playback state and bounded metadata through granted notification-listener access.

MCP: [`dikciz_media_sessions_list`](command-reference.md#dikciz_media_sessions_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.mediaSessionsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## microphoneRecord

Record microphone audio to an AAC M4A file and return its path for fileRead/download. durationMilliseconds defaults to 3000. Requires microphone access and Android foreground eligibility. This is not cellular call capture.

MCP: [`dikciz_microphone_record`](command-reference.md#dikciz_microphone_record). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.microphoneRecord` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## microphoneSession

Start, inspect, stop or cancel one process-owned microphone recording. Requires foreground microphone access. Saved M4A is reported only after successful finalization. Cancellation/failure removes incomplete output. Shares ownership with microphoneRecord. Not call audio or a background recording service.

MCP: [`dikciz_microphone_session`](command-reference.md#dikciz_microphone_session). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.microphoneSession` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.microphoneSession.action.start` | action=start | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.microphoneSession.action.status` | action=status | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.microphoneSession.action.stop` | action=stop | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.microphoneSession.action.cancel` | action=cancel | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## microphoneStreamForget

Release retained audio and metadata for one terminal stream. Active or unconfirmed hardware cleanup is refused.

MCP: [`dikciz_microphone_stream_forget`](command-reference.md#dikciz_microphone_stream_forget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.microphoneStreamForget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## microphoneStreamRead

Read whole PCM chunks and terminal events after cursor. Save nextCursor, drain hasMore and inspect historyGap/lostEvents. Format and monotonic timing metadata accompany actual AudioRecord samples. Optional bounded long polling works across every ordinary binding.

MCP: [`dikciz_microphone_stream_read`](command-reference.md#dikciz_microphone_stream_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.microphoneStreamRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## microphoneStreamStart

Start actual microphone PCM16 little-endian capture with a dedicated Android foreground service and Stop notification. Start requires foreground eligibility and microphone access; recording can continue in the background. Replay survives client disconnect, not process death. Microphone ownership is shared with recording, recognition and video. No cellular call audio.

MCP: [`dikciz_microphone_stream_start`](command-reference.md#dikciz_microphone_stream_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.microphoneStreamStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## microphoneStreamStop

Request microphone-stream stop. Poll read/list until terminal and hardwareReleaseConfirmed. Does not discard retained audio.

MCP: [`dikciz_microphone_stream_stop`](command-reference.md#dikciz_microphone_stream_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.microphoneStreamStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## microphoneStreamsList

Page process-owned microphone-stream metadata without returning audio. Follow hasMore. Process death loses these records.

MCP: [`dikciz_microphone_streams_list`](command-reference.md#dikciz_microphone_streams_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.microphoneStreamsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## museOpen

Open Muse (launch), or share text to Muse's exported SEND handler / PROCESS_TEXT handler when one exists, falling back to a plain launch with the fallback reported. Requires the Muse bridge enabled on the phone. Explicit command.museOpen grant only; scripts need commandMuse.

MCP: [`dikciz_muse_open`](command-reference.md#dikciz_muse_open). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.museOpen` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.launch` | action=launch | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.shareText` | action=shareText | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.museOpen.action.processText` | action=processText | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## museStatus

Muse app presence as verified at runtime: installed, version, launchable, exported SEND/PROCESS_TEXT handlers in the Muse package, bridge enabled. No Muse API is assumed; deep links are not invented. Explicit command.museStatus grant only.

MCP: [`dikciz_muse_status`](command-reference.md#dikciz_muse_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.museStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## nasBackupRun

Create an encrypted backup archive and write it to the owner-configured NAS target (synced folder or https PUT/WebDAV), verify by sha256 read-back, and apply retention within the target folder and filename pattern only. Uses the phone-opted-in Keystore-wrapped passphrase, or a caller passphrase for this run. dryRun validates configuration without writing. Explicit grant only; target/credentials are phone-configured.

MCP: [`dikciz_nas_backup_run`](command-reference.md#dikciz_nas_backup_run). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.nasBackupRun` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## nativeDataStatus

Discover direct Android data resources, columns, operations and permission state. No UI automation or root.

MCP: [`dikciz_native_data_status`](command-reference.md#dikciz_native_data_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.nativeDataStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## nfcRead

Wait for a presented NFC tag and read its NDEF bytes and technology inventory. Open and unlock Frecency. No tag/hardware/timeout are explicit. Reader mode and tag connections are released.

MCP: [`dikciz_nfc_read`](command-reference.md#dikciz_nfc_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.nfcRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## nfcStatus

Read NFC adapter availability and enabled state without changing it.

MCP: [`dikciz_nfc_status`](command-reference.md#dikciz_nfc_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.nfcStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## nfcTransceive

Perform one raw command/response on a presented tag using an explicit supported technology. Device-specific bytes may modify a tag. Android technology restrictions apply. Connections close after this request.

MCP: [`dikciz_nfc_transceive`](command-reference.md#dikciz_nfc_transceive). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.nfcTransceive` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.nfcTransceive.technology.IsoDep` | technology=IsoDep | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.nfcTransceive.technology.NfcA` | technology=NfcA | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.nfcTransceive.technology.NfcB` | technology=NfcB | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.nfcTransceive.technology.NfcF` | technology=NfcF | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.nfcTransceive.technology.NfcV` | technology=NfcV | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.nfcTransceive.technology.MifareClassic` | technology=MifareClassic | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.nfcTransceive.technology.MifareUltralight` | technology=MifareUltralight | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## nfcWrite

Wait for a tag and write a validated NDEF message. format=true explicitly permits formatting an unformatted compatible tag. Read-back verification is reported. Open/unlock Frecency and present the intended tag; writes may have partial effects.

MCP: [`dikciz_nfc_write`](command-reference.md#dikciz_nfc_write). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.nfcWrite` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## notificationManage

Dismiss or snooze an active notification, or submit a free-form inline reply (messaging: the reply is sent as the owner) through a short-lived bound action token from notificationsList.actions. Dismiss/snooze require the app to be action-allowed and reply requires it to be reply-allowed in the private per-app notification policy, plus the phone-only second gate; Android listener access alone is not sufficient. Submission does not confirm remote delivery.

MCP: [`dikciz_notification_manage`](command-reference.md#dikciz_notification_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.notificationManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.notificationManage.action.dismiss` | action=dismiss | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.notificationManage.action.snooze` | action=snooze | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.notificationManage.action.reply` | action=reply | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## notificationsImportant

Narrow important-notifications projection: policy-filtered (metadata-only by default, full only for owner-opted apps, hidden apps excluded), no action tokens. Placed widgets may call it only when their widget address is owner-enrolled in Privileged settings; other actors need the explicit command.notificationsImportant grant. Requires the phone-only notification gate.

MCP: [`dikciz_notifications_important`](command-reference.md#dikciz_notifications_important). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.notificationsImportant` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## notificationsList

Read current notifications directly through the enabled notification listener, including bounded text and short-lived action tokens.

MCP: [`dikciz_notifications_list`](command-reference.md#dikciz_notifications_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.notificationsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## openAutomationSetup

Open the native Frecency Automation access sheet so the phone owner can grant the Android access a denied action needs.

MCP: [`dikciz_open_automation_setup`](command-reference.md#dikciz_open_automation_setup). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.openAutomationSetup` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## ownShortcutsPublish

Publish Frecency's own dynamic shortcuts (closed kinds: home, drawer, askMuse, shareInbox, bridges) or clear them with an empty list. Owner-only and non-delegable. Shortcut intents carry only the closed kind; no caller text or arbitrary component can ride a published shortcut.

MCP: [`dikciz_own_shortcuts_publish`](command-reference.md#dikciz_own_shortcuts_publish). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.ownShortcutsPublish` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## packageInfo

Read installed version and launch component through Android PackageManager without shell privileges.

MCP: [`dikciz_package_info`](command-reference.md#dikciz_package_info). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.packageInfo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## packagesWatch

Watched sideloaded packages: installed state, versionName/versionCode, baseline versionCode recorded when the watch was set, and changedSinceBaseline. Play pending updates have no general API and are not scraped; packageChanged journal events fire on actual updates.

MCP: [`dikciz_packages_watch`](command-reference.md#dikciz_packages_watch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.packagesWatch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## pageManage

Page structure management. action create: optional pageId reference page (default selected), title, axis horizontal|vertical (default horizontal) and side before|after (default after); the new empty page is selected. delete: pageId and confirm true; refuses the last page, a locked page, or a page containing a locked widget; widgets on the page are deleted with it. rename: pageId and title. move: pageId and direction left|right|up|down, swapping with the neighbouring page. lock: pageId and locked. setHome: pageId. Locked pages refuse rename, move and delete. Blocked in safe mode. Returns the page record with address, position, lock, home/selected state and counts. Page moves change widget addresses; rediscover them with dikciz_home_get.

MCP: [`dikciz_page_manage`](command-reference.md#dikciz_page_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.pageManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.create` | action=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.rename` | action=rename | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.move` | action=move | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.lock` | action=lock | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.pageManage.action.setHome` | action=setHome | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookActivate

Owner-only activation administration: activate pins the exact current revision in private storage so it may run, deactivate removes the pin, resetRunState clears this playbook's run/idempotency records. Explicit command.playbookActivate grants are inert for scoped tokens and scripts; activation is an owner act (phone UI or owner token).

MCP: [`dikciz_playbook_activate`](command-reference.md#dikciz_playbook_activate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookActivate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.playbookActivate.action.activate` | action=activate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.playbookActivate.action.deactivate` | action=deactivate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.playbookActivate.action.resetRunState` | action=resetRunState | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookDelete

Delete one playbook definition with expectedRevision CAS. Run records are retained. Explicit command.playbookDelete grant only.

MCP: [`dikciz_playbook_delete`](command-reference.md#dikciz_playbook_delete). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookDelete` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookRead

Read one playbook definition document with its revision and activation state. Needs playbooks.read or the explicit command.playbookRead grant.

MCP: [`dikciz_playbook_read`](command-reference.md#dikciz_playbook_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookRollback

Roll back one recorded run: execute its completed steps' rollback actions in reverse through the full pipeline, verified against each step's from-state where detectable. Resumable and idempotent: already-rolled-back steps are skipped. dryRun reports the plan only. Needs explicit command.playbookRollback plus the rollback inner grants.

MCP: [`dikciz_playbook_rollback`](command-reference.md#dikciz_playbook_rollback). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookRollback` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookRun

Run one owner-activated playbook as a verified multi-step workflow: detect state before each step (unknown state aborts, never guesses), dispatch each allowlisted inner action through the full grant/policy/presence pipeline under your actor, poll its postcondition, honour retryOnce/goto failure policies, bounded steps and time. dryRun validates, detects the current state and reports planned transitions plus per-action grant checks without acting (works inactive and in safe mode). idempotencyKey makes retries safe. rollbackOnFailure runs recorded rollback actions in reverse after a failure. Needs explicit command.playbookRun plus every inner action and detection read grant; no bundle includes running.

MCP: [`dikciz_playbook_run`](command-reference.md#dikciz_playbook_run). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookRun` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookRuns

List recorded playbook/machine runs (newest first) or read one by runId: state, revision, per-step outcomes and rollback availability. Scoped actors see only their own runs. Explicit command.playbookRuns grant only. Works in safe mode.

MCP: [`dikciz_playbook_runs`](command-reference.md#dikciz_playbook_runs). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookRuns` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookSave

Save (create or replace) one playbook definition with expectedRevision CAS (empty string creates only). Saving never activates: a changed revision is inactive until the owner activates it on the phone or with an owner playbookActivate. Explicit command.playbookSave grant only; no bundle includes authoring.

MCP: [`dikciz_playbook_save`](command-reference.md#dikciz_playbook_save). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookSave` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbookValidate

Dry-run validate a playbook document (or a stored id): strict schema, closed action allowlist, state reachability, input placeholders. Writes nothing, activates nothing. Needs playbooks.read or the explicit command.playbookValidate grant. Works in safe mode.

MCP: [`dikciz_playbook_validate`](command-reference.md#dikciz_playbook_validate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbookValidate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## playbooksList

List playbook definitions on shared storage with title, package, states, action types, revision and whether the exact revision is owner-activated. Invalid files are reported as invalid rows, never executed. Needs playbooks.read or the explicit command.playbooksList grant. Works in safe mode.

MCP: [`dikciz_playbooks_list`](command-reference.md#dikciz_playbooks_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.playbooksList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyConfirm

Approve or deny a pending policy owner-confirmation. Phone UI only; approvals are single-use, bound to the exact actor and canonical arguments, and expire in 120 seconds.

MCP: [`dikciz_policy_confirm`](command-reference.md#dikciz_policy_confirm). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyConfirm` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.policyConfirm.decision.approve` | decision=approve | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.policyConfirm.decision.deny` | decision=deny | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyGet

Read the owner policy document (restrict-only rules), its revision, degraded state and pending confirmations. Owner only; policy state is private and excluded from backup, sync and undo.

MCP: [`dikciz_policy_get`](command-reference.md#dikciz_policy_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policySimulate

Dry-run/explain a policy decision for a command type or automation action, optionally as another actor kind with hypothetical context overrides or a hypothetical document. Overrides are labelled hypothetical and can never authorise a real call. Owner only.

MCP: [`dikciz_policy_simulate`](command-reference.md#dikciz_policy_simulate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policySimulate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyUpdate

Replace the owner policy document under compare-and-swap: expectedRevision must match the current revision from dikciz_policy_get. Rules only ever restrict existing grants; they cannot grant or widen access. Owner only; emergencyDisabled is sensitive admin (owner token allowed).

MCP: [`dikciz_policy_update`](command-reference.md#dikciz_policy_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## policyValidate

Validate a candidate policy document without storing it: errors, warnings (including automation-action twins a command rule does not cover) and the revision it would have. Owner only.

MCP: [`dikciz_policy_validate`](command-reference.md#dikciz_policy_validate). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.policyValidate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## presenceGet

Read screen/keyguard/user-present state and a heuristic phone-in-hand signal (inHand/onSurface/unknown with confidence and the signals used; never certainty). Sampling is on demand over a short sensor window, not continuous monitoring. Explicit command.presenceGet grant only; not widget-safe.

MCP: [`dikciz_presence_get`](command-reference.md#dikciz_presence_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.presenceGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedAppState

Disable, enable, force-stop or clear data of an enrolled package through the allowlisted Shizuku facade (no generic shell). Explicit per-action selector grant only; there is no privileged write bundle. clearData and disabling a launcher/IME/telephony package need per-call phone confirmation; destructive caps apply. Critical packages and Frecency itself are refused. disable/enable are CAS-undoable; forceStop and clearData are not.

MCP: [`dikciz_privileged_app_state`](command-reference.md#dikciz_privileged_app_state). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedAppState` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppState.action.disable` | action=disable | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppState.action.enable` | action=enable | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppState.action.forceStop` | action=forceStop | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppState.action.clearData` | action=clearData | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedAppops

Set one allowlisted app-op mode (runInBackground, runAnyInBackground, wakeLock, postNotification, pictureInPicture, startForeground) for an enrolled package through the Shizuku facade. Explicit per-op selector grant only. CAS-undoable.

MCP: [`dikciz_privileged_appops`](command-reference.md#dikciz_privileged_appops). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedAppops` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppops.op.runInBackground` | op=runInBackground | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppops.op.runAnyInBackground` | op=runAnyInBackground | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppops.op.wakeLock` | op=wakeLock | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppops.op.postNotification` | op=postNotification | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppops.op.pictureInPicture` | op=pictureInPicture | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedAppops.op.startForeground` | op=startForeground | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedGet

Read privileged bridge state: Shizuku/accessibility/notification gates and epochs, dormant-holder suspension, target enrolments, destructive caps and usage, pending phone confirmations, and the per-app notification policy with migration proposals. Owner-only and non-delegable: explicit command.privilegedGet grants are inert. Works in safe mode.

MCP: [`dikciz_privileged_get`](command-reference.md#dikciz_privileged_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedPermission

Grant or revoke one runtime permission the enrolled target declares, through the allowlisted Shizuku facade. Enrolment is dimensional (package x permission). Explicit per-action selector grant only. Grants need per-call phone confirmation and count against the daily cap. CAS-undoable.

MCP: [`dikciz_privileged_permission`](command-reference.md#dikciz_privileged_permission). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedPermission` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedPermission.action.grant` | action=grant | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedPermission.action.revoke` | action=revoke | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedRole

Assign an enrolled package as holder of an allowlisted role (home, sms, browser, dialer, assistant) through the Shizuku facade, with holder read-back. Explicit per-role selector grant only. The home role needs per-call phone confirmation. CAS-undoable when a single previous holder can be restored.

MCP: [`dikciz_privileged_role`](command-reference.md#dikciz_privileged_role). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedRole` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedRole.role.home` | role=home | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedRole.role.sms` | role=sms | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedRole.role.browser` | role=browser | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedRole.role.dialer` | role=dialer | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedRole.role.assistant` | role=assistant | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedSetting

Write one enumerated setting through the Shizuku facade: headsUpNotificationsEnabled and wifiScanAlwaysEnabled (boolean), windowAnimationScale/transitionAnimationScale/animatorDurationScale (discrete 0..5 steps), stayOnWhilePluggedIn (bitmask 0..7), immersiveModeConfirmations (confirmed|prompt). Explicit per-setting selector grant only. Enabled-accessibility-services, enabled-notification-listeners, package verifier and location mode are permanently excluded. CAS-undoable.

MCP: [`dikciz_privileged_setting`](command-reference.md#dikciz_privileged_setting). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedSetting` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedSetting.settingId.headsUpNotificationsEnabled` | settingId=headsUpNotificationsEnabled | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedSetting.settingId.windowAnimationScale` | settingId=windowAnimationScale | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedSetting.settingId.transitionAnimationScale` | settingId=transitionAnimationScale | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedSetting.settingId.animatorDurationScale` | settingId=animatorDurationScale | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedSetting.settingId.stayOnWhilePluggedIn` | settingId=stayOnWhilePluggedIn | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedSetting.settingId.wifiScanAlwaysEnabled` | settingId=wifiScanAlwaysEnabled | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedSetting.settingId.immersiveModeConfirmations` | settingId=immersiveModeConfirmations | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedState

Read enrolled-target state through the Shizuku facade: package enabled state, permission grant, app-op mode, role holders or an allowlisted setting value. Reads are enrolment-gated per target (setting reads need no enrolment). Needs privileged.read or an explicit command.privilegedState selector grant, and the bridge owner-enabled on the phone. Works in safe mode.

MCP: [`dikciz_privileged_state`](command-reference.md#dikciz_privileged_state). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedState` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedState.kind.package` | kind=package | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedState.kind.permission` | kind=permission | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedState.kind.appops` | kind=appops | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedState.kind.role` | kind=role | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.privilegedState.kind.setting` | kind=setting | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## privilegedUpdate

Update privileged bridge state. Owner-only. Gate enablement, target enrolment, root-server opt-in, confirmation approval, dormant-holder reaffirmation and reset are phone-only enrolment acts refused for owner tokens and jobs; caps and notification policy are sensitive admin (owner token allowed). patch fields: reset, shizuku{enabled}, rootServerAllowed, enrolments[{packageName,operationClass,subTarget}], caps{clearDataPerDay,disablePerDay,permissionGrantPerDay,writesPerHour}, accessibility{enabled}, notification{enabled}, notificationPolicy{defaultMode,apps,replyAllowedApps,actionAllowedApps,mediaAllowedApps,importantWidgetAddresses}, reaffirmHolders (feature:holder ids), confirmations{approve,deny}. Optional expectedRevision CAS from privilegedGet. Enabling a gate bumps its dormant-grant epoch: pre-existing scoped/script holders are suspended until reaffirmed on the phone.

MCP: [`dikciz_privileged_update`](command-reference.md#dikciz_privileged_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.privilegedUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## profileSwitch

Switch the active profile in one journaled config revision: active profile, its selected/home page and its theme apply together. dryRun returns the diff and writes nothing. Optional expectedConfigRevision CAS. Emits profileChanged. Blocked in safe mode unless dryRun. Needs explicit command.profileSwitch or launcher.edit.v5.

MCP: [`dikciz_profile_switch`](command-reference.md#dikciz_profile_switch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.profileSwitch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## profilesList

List layout profiles (named views over the shared page set): id, title, pageIds, homePageId, selectedPageId, optional themeId/dock/gesture overrides, active profile, unassigned pages, and whether profiles are materialized (absent namespace means one implicit all-pages default profile). Pages outside the active profile are hidden from paging but remain editable; explicit selectPage to a hidden page still renders it. Needs explicit command.profilesList, launcher.read.v4 or launcher.edit.v5.

MCP: [`dikciz_profiles_list`](command-reference.md#dikciz_profiles_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.profilesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## profilesUpdate

Validated partial update: patch {upsert?[profile], delete?[profileId], activeProfileId?, saveCurrentAs?{id,title}}. First update materializes the implicit default profile. Deleting the active profile requires setting another active profile in the same patch; deleting every profile is rejected. Profile pageIds must exist; unassigned pages stay listed, never silently dropped. An upsert removing the selected/home page repairs the top-level selection into the active profile. Introducing a toggleDnd gesture override additionally needs the owner or explicit command.dndSet. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.profilesUpdate or launcher.edit.v5.

MCP: [`dikciz_profiles_update`](command-reference.md#dikciz_profiles_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.profilesUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## providerCatalogue

List installed Android app-widget providers with provider component, package, label, description, minimum and target-cell sizes, and configurable/reconfigurable flags. Optional query filters on label and package; offset/limit page the result (follow nextOffset while hasMore).

MCP: [`dikciz_provider_catalogue`](command-reference.md#dikciz_provider_catalogue). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.providerCatalogue` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## providerManage

action add: provider component from dikciz_provider_catalogue, optional pageId (default selected) and title. Binding or provider configuration may need the phone owner's approval, so the result state is added, bind_approval_pending or configuration_pending; verify with dikciz_home_get before claiming the widget exists. Only one provider add may be pending. action reconfigure: widgetAddress of a provider widget with a configuration activity; opens it on the phone and reports configuration_pending. Locked pages/widgets refuse. The echoed provider component (and default title on add) is null for a hidden provider without hidden authority. Blocked in safe mode.

MCP: [`dikciz_provider_manage`](command-reference.md#dikciz_provider_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.providerManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.providerManage.action.add` | action=add | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.providerManage.action.reconfigure` | action=reconfigure | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAccessInfo

Read the verified caller identity, effective grants, expiresAt, requestsPerMinute and exact smsAddresses restrictions. Restricted SMS reads require filter.address. Local owner bindings need no bearer token. Does not return credentials or verifiers.

MCP: [`dikciz_remote_access_info`](command-reference.md#dikciz_remote_access_info). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAccessInfo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAuthDisable

Allow headerless local-tunnel control while retaining the existing phone-configured verifier.

MCP: [`dikciz_remote_auth_disable`](command-reference.md#dikciz_remote_auth_disable). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAuthDisable` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAuthEnable

Require the existing phone-configured remote bearer credential on both remote control planes.

MCP: [`dikciz_remote_auth_enable`](command-reference.md#dikciz_remote_auth_enable). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAuthEnable` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteAuthStatus

Read remote WebSocket and MCP bearer-auth state without exposing its verifier.

MCP: [`dikciz_remote_auth_status`](command-reference.md#dikciz_remote_auth_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.remoteAuthStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## remoteTokens

Remote access-token administration. Explicit command/action grants can delegate these operations. Creating/updating/rotating credentials can confer full owner authority. catalog lists finite permission grants. list returns metadata; create requires name and permissions and returns its generated token once. update requires id and optional name/permissions/enabled/expiry/rate/SMS-address rules; rotate requires id and returns a replacement token once, invalidating the previous secret immediately; revoke requires id. Optional expiresAt is epoch milliseconds (0 means none), requestsPerMinute is 0..10000 (0 means unlimited), and smsAddresses is an exact address allowlist. Restricted SMS reads require filter.address. Authentication must be enabled before creating tokens. Existing tokens, including disabled tokens, prevent disabling or clearing authentication. Local owner bindings, full-owner credentials and explicit remoteTokens operation grants can administer tokens.

MCP: [`dikciz_remote_tokens`](command-reference.md#dikciz_remote_tokens). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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

MCP: [`dikciz_request_device_access`](command-reference.md#dikciz_request_device_access). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.requestDeviceAccess` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## reset

Restore the bundled Frecency configuration while retaining permitted unknown root namespaces. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace.

MCP: [`dikciz_config_reset`](command-reference.md#dikciz_config_reset). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.reset` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## resourceControl

Stop one resource: target script/widget disables future configuration work; imageStream/speechStream stops capture. Supply target and id, plus pageId for widgets. Legacy scriptId is accepted alone. target activation is the explicit owner-only activation action: units lists exact inactive unit keys (script:<id>, widget:<id>, customApp:<id> from automationStatus.inactiveUnitDetails) to pin; scoped tokens and placed content can never activate, and saving configuration never pins. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_resource_control`](command-reference.md#dikciz_resource_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.resourceControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.resourceControl.target.script` | target=script | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.resourceControl.target.widget` | target=widget | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.resourceControl.target.imageStream` | target=imageStream | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.resourceControl.target.speechStream` | target=speechStream | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.resourceControl.target.activation` | target=activation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## resourceUsage

Read measured process CPU/RAM/storage, UID network counters and command executor CPU grouped by actor. Explicitly excludes unmeasurable per-widget battery and WebView CPU attribution. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_resource_usage`](command-reference.md#dikciz_resource_usage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.resourceUsage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## restart

Acknowledge, then recreate the launcher and listeners without killing the process or changing saved configuration. Reconnect and verify a new instanceId through dikciz_device_info. safeMode true restarts into safe mode (bundled home page only, mutations blocked except recovery) and needs the explicit launcher.safeMode grant; a plain restart, including leaving safe mode with safeMode false, needs the explicit command.restart grant. Neither is part of launcher.edit.

MCP: [`dikciz_restart`](command-reference.md#dikciz_restart). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.restart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## roleRequest

Request the HOME role through the system dialog (owner confirms on the phone; result is requested, then verified by re-reading the holder). Only HOME is requestable by Frecency; assistant/sms/browser/dialer require component sets Frecency does not declare and must not declare merely to request roles, so those open the default-apps Settings screen and report settings_opened. Explicit command.roleRequest grant only.

MCP: [`dikciz_role_request`](command-reference.md#dikciz_role_request). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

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

MCP: [`dikciz_roles_list`](command-reference.md#dikciz_roles_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.rolesList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## screenshot

Capture a bounded PNG of the launcher.

MCP: [`dikciz_screenshot`](command-reference.md#dikciz_screenshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.screenshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## scriptAuthorityManage

Manage automation policy and subscription authority: policyUpsert, policyDelete, subscriptionUpsert, subscriptionDelete. Owner-only and non-delegable: explicit grants are inert for scoped tokens. policy: {id,title,enabled,capabilities,actions,mediaSessionPackages,notificationActionPackages}. subscription: {scriptId,policyId,enabled,subscriptions:[{event,minimumIntervalMilliseconds,...}]}. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`dikciz_script_authority`](command-reference.md#dikciz_script_authority). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.scriptAuthorityManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptAuthorityManage.action.policyUpsert` | action=policyUpsert | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptAuthorityManage.action.policyDelete` | action=policyDelete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptAuthorityManage.action.subscriptionUpsert` | action=subscriptionUpsert | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptAuthorityManage.action.subscriptionDelete` | action=subscriptionDelete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## scriptLogs

Read the bounded, sanitized script-log snapshot.

MCP: [`dikciz_script_logs`](command-reference.md#dikciz_script_logs). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.scriptLogs` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## scriptManage

Manage script records: create, update, delete, enable, setSource. Sensitive explicit command.scriptManage grant only; no bundle. Source is syntax-checked before save. Automation policy/subscription authority is separate and owner-only (dikciz_script_authority). record: {title, enabled, language lua|javascript, apiVersion}. Optional expectedConfigRevision CAS; undo-journalled.

MCP: [`dikciz_script_manage`](command-reference.md#dikciz_script_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.scriptManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptManage.action.create` | action=create | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptManage.action.update` | action=update | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptManage.action.enable` | action=enable | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.scriptManage.action.setSource` | action=setSource | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## scrollBy

Scroll the selected page by an exact pixel delta.

MCP: [`dikciz_scroll_by`](command-reference.md#dikciz_scroll_by). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.scrollBy` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## scrollTo

Scroll the selected page to a semantic ID.

MCP: [`dikciz_scroll_to`](command-reference.md#dikciz_scroll_to). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.scrollTo` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchCollections

List local search collections and document counts. docs and tools are protected, rebuilt from the installed APK. Other collections contain only explicitly indexed owner content.

MCP: [`dikciz_search_collections`](command-reference.md#dikciz_search_collections). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchCollections` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchIndex

Atomically upsert, remove or clear owner search documents. Reserved docs/tools collections cannot be changed. Upsert replaces IDs and accepts at most 32 documents with id, title, text and optional aliases/uri. Remove requires ids; clear removes one collection. Search indexes do not crawl files or private data. Maximum 2000 documents per custom collection, 10000 overall. Mutations are unavailable in read-only mode.

MCP: [`dikciz_search_index`](command-reference.md#dikciz_search_index). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchIndex` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.searchIndex.action.upsert` | action=upsert | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.searchIndex.action.remove` | action=remove | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.searchIndex.action.clear` | action=clear | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProviderExecute

Execute one result by providerId and actionId from dikciz_search_providers_query; pass the same query for the web provider. Revalidated at fire time (provider still enabled, custom action still defined, app still installed and not hidden). File results are informational and return unsupported. Outcomes are honest: launched, requested, unsupported, unavailable or permission_required, never a claimed success that did not happen. Explicit command.searchProviderExecute grant only.

MCP: [`dikciz_search_provider_execute`](command-reference.md#dikciz_search_provider_execute). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProviderExecute` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProvidersGet

Read the ordered search provider registry (apps, contacts, files, web, settings, actions) with enabled state, privacy class (localOnly, localOnlySensitive, queryLeavesDeviceOnExecute), availability and reason, plus custom action titles/aliases. File roots and the web template are private state: bundle holders see counts/redaction only; owner and explicit command.searchProvidersGet holders see values. Custom action intent payloads are never returned. Contacts/files are disabled by default; contacts is unavailable in the hardened build (no contacts permission declared). Needs explicit command.searchProvidersGet, launcher.read.v4 or launcher.edit.v5.

MCP: [`dikciz_search_providers_get`](command-reference.md#dikciz_search_providers_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProvidersGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProvidersQuery

Run one query across enabled providers and return ranked results (exact title, prefix, alias, substring, subtitle, web last; frecency score and provider order break ties within a tier). Results carry providerId, providerKind, actionId, title, subtitle, tier and score only; custom intent payloads are never returned and custom-action subtitles name the destination scheme class only (the owner drawer names the exact destination, so a spoofed title cannot present as an app or Settings result). Contacts/files providers are skipped with grant_required unless the caller also holds contacts/files authority. The web provider matches locally; the query leaves the device only on execute. Explicit command.searchProvidersQuery grant only; no bundle includes it.

MCP: [`dikciz_search_providers_query`](command-reference.md#dikciz_search_providers_query). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProvidersQuery` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchProvidersUpdate

Validated partial update: patch {providers?[{id,kind,enabled,title}], customActions?[{id,title,aliases,intentAction,data}] or null, fileRoots?[absolute paths], webSearchUrlTemplate? (https URL containing {query}, plain host, no userinfo)}. Custom actions, file roots and the web template are private security-policy state, never written to the public config document; writing them needs the owner or explicit command.searchProvidersUpdate plus command.searchProviderExecute (launcher.edit.v5 edits provider enable/order only). Custom actions are a closed allowlist: VIEW with https/http/geo/market data, DIAL with tel data, SENDTO with mailto/sms/smsto data; data is required and shape-checked, no component or extras, no direct-call/settings/share actions. File roots are canonicalized and app-private/system roots are rejected. Optional expectedConfigRevision CAS. Journaled for undo (config part). Blocked in safe mode. Needs explicit command.searchProvidersUpdate or launcher.edit.v5.

MCP: [`dikciz_search_providers_update`](command-reference.md#dikciz_search_providers_update). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchProvidersUpdate` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchQuery

Search offline collections with weighted BM25, exact identifier boosts, prefixes, authored aliases and bounded typo correction. No model or network. collection defaults to docs; tools returns current input schemas permitted by trusted turn access; files searches the metadata-only file index (files.read.v2, name/path/size/mtime, never contents). Results include excerpts and IDs for searchRead. Plain text only, no SQL or FTS operators. Follow total/hasMore with limit and offset.

MCP: [`dikciz_search_query`](command-reference.md#dikciz_search_query). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchQuery` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## searchRead

Read the full text of one exact search result ID in a collection. docs is the default. tools returns a live contract only when permitted by trusted turn access. Never reads paths or external URLs.

MCP: [`dikciz_search_read`](command-reference.md#dikciz_search_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.searchRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## selectPage

Select one page by its stable ID.

MCP: [`dikciz_select_page`](command-reference.md#dikciz_select_page). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.selectPage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sensorReadings

Read a bounded sample window for all hardware sensors, including multiple sensors of one type. sensorId comes from this inventory. Follow hasMore. Each sensor reports actual values, accuracy, timestamp or an explicit unavailable reason. Registrations stop when the request ends.

MCP: [`dikciz_sensor_readings`](command-reference.md#dikciz_sensor_readings). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sensorReadings` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sensorStreamRead

Read raw ordered samples after a sequence cursor. Pass nextSequence to continue. lostSamples reports samples evicted before this read. Reads leave other cursors unchanged.

MCP: [`dikciz_sensor_stream_read`](command-reference.md#dikciz_sensor_stream_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sensorStreamRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sensorStreamStart

Start a caller-owned raw Android sensor session. Discover sensorId with sensorReadings. Sampling period is a request. Background capture explicitly starts a foreground service.

MCP: [`dikciz_sensor_stream_start`](command-reference.md#dikciz_sensor_stream_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sensorStreamStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sensorStreamStatus

Read a sensor session's observed rate, newest sample age, retained and evicted counts, deadline and terminal reason.

MCP: [`dikciz_sensor_stream_status`](command-reference.md#dikciz_sensor_stream_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sensorStreamStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sensorStreamStop

Release the Android listener and any wake lease for a caller-owned sensor session.

MCP: [`dikciz_sensor_stream_stop`](command-reference.md#dikciz_sensor_stream_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sensorStreamStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sensorTriggerStatus

Read sensor-trigger definitions with per-trigger availability (sensor present, permission-free, armed by a subscriber) and last coarsened state. Light, proximity and motion are permission-free; step needs ACTIVITY_RECOGNITION, which this build does not declare, so step triggers never arm. Needs sensors.read.v2 or the explicit command.sensorTriggerStatus grant. Works in safe mode.

MCP: [`dikciz_sensor_trigger_status`](command-reference.md#dikciz_sensor_trigger_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sensorTriggerStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## setText

Set an editable text input or text widget by semantic ID.

MCP: [`dikciz_set_text`](command-reference.md#dikciz_set_text). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.setText` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shareInboxList

List pending received shares (owner-only): metadata, text digest and, for the owner, bounded text. Streams stay in private storage until forwarded or discarded; expiry is 24 h.

MCP: [`dikciz_share_inbox_list`](command-reference.md#dikciz_share_inbox_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shareInboxList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shareInboxManage

Forward a received share to an allowlisted destination, save it as a searchable note, or discard it (owner-only). Forwarding re-shares Frecency's own copy; the sender's URI grant is never forwarded. Streams are never auto-forwarded.

MCP: [`dikciz_share_inbox_manage`](command-reference.md#dikciz_share_inbox_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shareInboxManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.shareInboxManage.action.forward` | action=forward | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.shareInboxManage.action.discard` | action=discard | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.shareInboxManage.action.saveNote` | action=saveNote | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shareSend

Send text and/or files through ACTION_SEND/SEND_MULTIPLE to an allowlisted destination, the system chooser, or (owner only) an explicit package/component. Scoped callers must use a destinationId from the private allowlist or the chooser; explicit targets are owner-only, so a scoped grant cannot exfiltrate to an arbitrary app. URIs must be content:// or a /sdcard path; files are copied to Frecency's own outbox and re-shared under its FileProvider with a read grant — private filesDir paths are refused and sender grants are never forwarded. Requires the share bridge enabled. Explicit command.shareSend grant only.

MCP: [`dikciz_share_send`](command-reference.md#dikciz_share_send). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shareSend` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shell

Run a command through su by default, or as the launcher app user when root is false.

MCP: [`dikciz_shell`](command-reference.md#dikciz_shell). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shell` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionForget

Remove one terminal shell session and its retained output. Refuses active sessions; stop and observe completion first.

MCP: [`dikciz_shell_session_forget`](command-reference.md#dikciz_shell_session_forget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionForget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionRead

Read retained shell events from an integer cursor. Follow nextCursor/hasMore; historyGap/lostEvents exposes overwritten history. Optional waitMilliseconds long-polls for an event or completion. Pages also respect the shared response-byte budget.

MCP: [`dikciz_shell_session_read`](command-reference.md#dikciz_shell_session_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionStart

Start a process-owned shell session using the existing shell-stream runner. Read incremental events from any ordinary binding, including HTML/Lua, after transport disconnects. root defaults false (app sandbox); set true only for explicit root. Output history is bounded and gaps are explicit. Sessions end with the app process.

MCP: [`dikciz_shell_session_start`](command-reference.md#dikciz_shell_session_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionStop

Request cancellation of one process-owned shell session. Read until active=false and inspect the terminal event. Cancellation does not roll back side effects.

MCP: [`dikciz_shell_session_stop`](command-reference.md#dikciz_shell_session_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellSessionsList

List process-owned active and retained terminal shell sessions, newest first, without output contents.

MCP: [`dikciz_shell_sessions_list`](command-reference.md#dikciz_shell_sessions_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellSessionsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellStream

Stream command output through SSE log notifications. Opt in with params._meta io.modelcontextprotocol/logLevel=info. timeoutMilliseconds=0 runs until cancellation. Root defaults to true; set false for app permissions.

MCP: [`dikciz_shell_stream`](command-reference.md#dikciz_shell_stream). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellStream` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shellStreamStop

Stop a stream owned by the same MCP session.

MCP: [`dikciz_shell_stream_stop`](command-reference.md#dikciz_shell_stream_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shellStreamStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shizukuStatus

Read Shizuku bridge status: not_installed, not_running, permission_required, ready, disabled_by_owner, version_unsupported or root_server_refused, with server uid/mode for owner and privileged.read holders. Shizuku is never auto-started; not running after a reboot is normal. Needs privileged.read or the explicit command.shizukuStatus grant. Works in safe mode.

MCP: [`dikciz_shizuku_status`](command-reference.md#dikciz_shizuku_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shizukuStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shortcutLaunch

Launch one app shortcut via LauncherApps.startShortcut, re-checking shortcut-host permission and hidden authority at launch time. Explicit command.shortcutLaunch grant or apps.launch.v2; scripts need commandShortcuts.

MCP: [`dikciz_shortcut_launch`](command-reference.md#dikciz_shortcut_launch). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shortcutLaunch` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## shortcutPin

Pin or unpin one app shortcut for this launcher via LauncherApps.pinShortcuts (shortcut-host permission required). Pinned state is Android state; the catalogue reports it. Explicit command.shortcutPin grant only.

MCP: [`dikciz_shortcut_pin`](command-reference.md#dikciz_shortcut_pin). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.shortcutPin` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## simList

Read active SIM subscriptions and own phone numbers directly, without opening Settings. Returns subscriptionId, slotIndex, displayName, carrierName, nullable phoneNumber and phoneNumberStatus (available, unavailable, permission_required, access_denied or unsupported), plus defaultSmsSubscriptionId and phoneNumberPermissionGranted. Requires READ_PHONE_STATE; numbers additionally need READ_PHONE_NUMBERS. Missing number permission preserves SIM metadata and returns targeted permissionRequest; autoRequestPermissions opts into owner review. Android may not supply a number. Follow hasMore for pagination.

MCP: [`dikciz_sim_list`](command-reference.md#dikciz_sim_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.simList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## smsSend

Submit an SMS through Android SmsManager. Required idempotencyKey prevents duplicate sends across retries and launcher restarts. Poll smsStatus for sent and delivery outcomes; accepted is not sent. Select a SIM explicitly when there is no default.

MCP: [`dikciz_sms_send`](command-reference.md#dikciz_sms_send). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.smsSend` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## smsStatus

Read the persisted state for an SMS submitted by Frecency, without returning its recipient or body. Delivery remains unknown until a carrier callback arrives.

MCP: [`dikciz_sms_status`](command-reference.md#dikciz_sms_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.smsStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## snapshot

Read the current semantic launcher UI tree.

MCP: [`dikciz_snapshot`](command-reference.md#dikciz_snapshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.snapshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sosControl

arm starts missed-check-in monitoring; trigger starts the configured cancellation grace; checkIn resets the deadline; cancel stops future sends. arm/trigger require confirm=true, SMS, precise location and notification access. Foreground start required. Android can delay alarms or stop execution. On reboot, an armed run needs owner review. No emergency service is called.

MCP: [`dikciz_sos_control`](command-reference.md#dikciz_sos_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sosControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.sosControl.action.arm` | action=arm | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.sosControl.action.trigger` | action=trigger | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.sosControl.action.checkIn` | action=checkIn | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.sosControl.action.cancel` | action=cancel | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sosPlanSave

Save an inactive SOS plan with exact recipient phone numbers, message template and bounded check-in/update timings. Does not arm or send. Tokens: {location}, {accuracyMeters}, {timestamp}. Cancel an active run before editing. Contacts are never modified.

MCP: [`dikciz_sos_plan_save`](command-reference.md#dikciz_sos_plan_save). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sosPlanSave` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sosPreview

Preview exact contacts, message and available cached location without sending or arming.

MCP: [`dikciz_sos_preview`](command-reference.md#dikciz_sos_preview). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sosPreview` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## sosStatus

Read the saved SOS plan, durable run state, deadline and idempotency keys for smsStatus delivery inspection. Accepted updates are not confirmed delivery. warning reports observed countdown presentation, unlocked-screen visibility, remainingSeconds, alarmVolume and speechState. Warning audio follows Android volume/DND and never proves the owner heard it.

MCP: [`dikciz_sos_status`](command-reference.md#dikciz_sos_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.sosStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechLanguages

Query the selected recognition provider for paginated installed, pending, downloadable on-device and online languages. Android 13+. No microphone capture. Provider support and errors are explicit.

MCP: [`dikciz_speech_languages`](command-reference.md#dikciz_speech_languages). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechLanguages` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechLanguages.mode.onDevice` | mode=onDevice | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechLanguages.mode.system` | mode=system | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechModelDownload

Explicitly request recognition-model download and wait for available/scheduled/error. May use network data and Android owner confirmation. Android 14+. Scheduled does not mean available. Timeout cannot cancel provider work. Poll speechModelStatus for progress while this request runs.

MCP: [`dikciz_speech_model_download`](command-reference.md#dikciz_speech_model_download). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechModelDownload` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechModelDownload.mode.onDevice` | mode=onDevice | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechModelDownload.mode.system` | mode=system | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechModelStatus

Read current/last process-owned model request and provider progress. Does not resume observation after timeout, scheduled callback or process death.

MCP: [`dikciz_speech_model_status`](command-reference.md#dikciz_speech_model_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechModelStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechRecognitionStatus

Discover Android speech recognition and strict on-device availability without recording. Reports whether recognition is active.

MCP: [`dikciz_speech_recognition_status`](command-reference.md#dikciz_speech_recognition_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechRecognitionStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechRecognitionStop

Cancel the active speech recognition request and destroy its Android recognizer. Returns idle when no request is active.

MCP: [`dikciz_speech_recognition_stop`](command-reference.md#dikciz_speech_recognition_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechRecognitionStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechRecognize

Recognize microphone speech and return text, alternatives and confidence. mode defaults to onDevice, which never falls back to a network recognizer. system explicitly allows the installed service to use its network backend. Requires microphone permission and foreground eligibility. Use speechRecognitionStop to cancel.

MCP: [`dikciz_speech_recognize`](command-reference.md#dikciz_speech_recognize). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechRecognize` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechRecognize.mode.onDevice` | mode=onDevice | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechRecognize.mode.system` | mode=system | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechSpeak

Speak text through the Android text-to-speech engine and device audio output. Returns only after synthesis completes. Does not inject speech into cellular calls.

MCP: [`dikciz_speech_speak`](command-reference.md#dikciz_speech_speak). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechSpeak` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechStop

Stop active Frecency text-to-speech output. The original request returns speech_cancelled. Idle is explicit.

MCP: [`dikciz_speech_stop`](command-reference.md#dikciz_speech_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechStreamForget

Remove one completed speech stream and its replayed transcripts. Active sessions must stop first.

MCP: [`dikciz_speech_stream_forget`](command-reference.md#dikciz_speech_stream_forget). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechStreamForget` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechStreamRead

Read bounded partial/final speech events with exclusive cursor, historyGap, lostEvents and terminal state. Does not start capture. Retained in memory for five minutes after completion. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_speech_stream_read`](command-reference.md#dikciz_speech_stream_read). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechStreamRead` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechStreamStart

Start foreground microphone speech recognition with partial-result replay. Requires Android microphone access and a recognition provider. Accepted is not recognized; read state/events. Provider may emit only a final result. No automatic fallback from onDevice to system.

MCP: [`dikciz_speech_stream_start`](command-reference.md#dikciz_speech_stream_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechStreamStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechStreamStart.mode.onDevice` | mode=onDevice | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.speechStreamStart.mode.system` | mode=system | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechStreamStop

Stop one owned speech session and report actual cleanup state. Does not cancel another session. Requires the matching explicit operation grant for scoped remote clients.

MCP: [`dikciz_speech_stream_stop`](command-reference.md#dikciz_speech_stream_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechStreamStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechStreamsList

List at most four retained speech streams without transcript payloads.

MCP: [`dikciz_speech_streams_list`](command-reference.md#dikciz_speech_streams_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechStreamsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechSynthesize

Synthesize text into a saved WAV audio file without playing it. Shares voice, language, rate, pitch, timeout and cancellation with speechSpeak. Read the saved path through fileRead/download.

MCP: [`dikciz_speech_synthesize`](command-reference.md#dikciz_speech_synthesize). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechSynthesize` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## speechVoices

List voices from the installed Android TTS engine, including language, quality, latency and network requirement. Follow hasMore.

MCP: [`dikciz_speech_voices`](command-reference.md#dikciz_speech_voices). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.speechVoices` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## stateDiff

Diff two of your state snapshots (fromId/toId) or two client-supplied documents (from/to, each capped at 256 KiB). Stored snapshots are re-filtered under your current authority before diffing; without hidden authority, aggregate apps/notifications counts in stored snapshots null out when a hide list applies (truncated per-package detail cannot subtract a hidden package exactly). Output is capped and reports truncated plus per-cap counts. Explicit command.stateDiff grant only.

MCP: [`dikciz_state_diff`](command-reference.md#dikciz_state_diff). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.stateDiff` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## stateSnapshot

Capture a bounded, actor-bound state snapshot (device, launcher, foreground, notifications counts, apps) filtered by the caller's authority at capture time and re-filtered on read. Returns snapshotId and the captured sections; pass baselineId to also diff against an earlier snapshot of yours. Stored privately, capped and expiring. Explicit command.stateSnapshot grant only.

MCP: [`dikciz_state_snapshot`](command-reference.md#dikciz_state_snapshot). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.stateSnapshot` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## systemSetting

Read or write an allowlisted system setting. Set requires owner-granted Modify system settings and returns read-back.

MCP: [`dikciz_system_setting`](command-reference.md#dikciz_system_setting). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.systemSetting` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.get` | action=get | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.set` | action=set | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.setting.brightness` | setting=brightness | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.setting.automaticBrightness` | setting=automaticBrightness | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.setting.automaticRotation` | setting=automaticRotation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.setting.rotation` | setting=rotation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.setting.screenTimeoutMilliseconds` | setting=screenTimeoutMilliseconds | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.get.setting.brightness` | action=get, setting=brightness | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.get.setting.automaticBrightness` | action=get, setting=automaticBrightness | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.get.setting.automaticRotation` | action=get, setting=automaticRotation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.get.setting.rotation` | action=get, setting=rotation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.get.setting.screenTimeoutMilliseconds` | action=get, setting=screenTimeoutMilliseconds | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.set.setting.brightness` | action=set, setting=brightness | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.set.setting.automaticBrightness` | action=set, setting=automaticBrightness | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.set.setting.automaticRotation` | action=set, setting=automaticRotation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.set.setting.rotation` | action=set, setting=rotation | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.systemSetting.action.set.setting.screenTimeoutMilliseconds` | action=set, setting=screenTimeoutMilliseconds | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tap

Tap one actionable semantic ID.

MCP: [`dikciz_tap`](command-reference.md#dikciz_tap). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tap` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## taskerRun

Run an allowlisted Tasker task by exact name via Tasker's external-access broadcast. Tasker tasks are arbitrary automation: explicit command.taskerRun grant only, no bundle; scripts need commandTasker. Only tasks on the private allowlist run, for every actor including the owner. Variables are bounded lowercase local variables. Outcome is submitted, never delivered: Tasker completion broadcasts are unauthenticated and are not trusted.

MCP: [`dikciz_tasker_run`](command-reference.md#dikciz_tasker_run). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.taskerRun` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## termuxRun

Run an argv-only command in Termux via the RUN_COMMAND intent. This is arbitrary code execution as the Termux user: explicit command.termuxRun grant only, no bundle, denied to widgets/custom apps; scripts need commandTermux. path must be absolute under an allowlisted root (default Termux home/prefix); no shell form, no environment map, workdir under allowlisted roots. Requires the bridge enabled on the phone, the com.termux.permission.RUN_COMMAND permission granted, and Termux allow-external-apps=true. Results return through a token-bound exactly-once PendingIntent; timeout reports outcome unknown, never success.

MCP: [`dikciz_termux_run`](command-reference.md#dikciz_termux_run). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.termuxRun` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.switchToNewSessionAndOpenActivity` | sessionAction=switchToNewSessionAndOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.keepCurrentSessionAndOpenActivity` | sessionAction=keepCurrentSessionAndOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.switchToNewSessionAndDontOpenActivity` | sessionAction=switchToNewSessionAndDontOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.termuxRun.sessionAction.keepCurrentSessionAndDontOpenActivity` | sessionAction=keepCurrentSessionAndDontOpenActivity | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## termuxStatus

Termux bridge posture: installed, version, RUN_COMMAND permission granted, bridge enabled, allowed roots, recent run registry (metadata only). allow-external-apps is unverifiable before a run and is reported as such. Explicit command.termuxStatus grant only; no bundle.

MCP: [`dikciz_termux_status`](command-reference.md#dikciz_termux_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.termuxStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## themeApply

Apply a themeId from dikciz_launcher_catalogue. Like the native theme picker this clears the launcher background, widget style defaults and per-widget style overrides, except overrides on locked pages and locked widgets are preserved and counted in preservedStyleOverrides. Blocked in safe mode.

MCP: [`dikciz_theme_apply`](command-reference.md#dikciz_theme_apply). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.themeApply` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tokenLifecycle

Token lifecycle completion. action=status lists visible tokens (owner: all; scoped: self and descendants) with expiry state, days to expiry, credential age, rotation due, last used, lineage and dormant suspension. action=pruneExpired revokes expired tokens the caller may administer (optional ids subset) and reports orphaned descendants, which become effectively disabled rather than silently deleted. Rotation itself stays remoteTokens rotate (secret shown once); expiry is enforced at authentication. Explicit per-action grants only.

MCP: [`dikciz_token_lifecycle`](command-reference.md#dikciz_token_lifecycle). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tokenLifecycle` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.tokenLifecycle.action.status` | action=status | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.tokenLifecycle.action.pruneExpired` | action=pruneExpired | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## torchControl

Observe flash-camera torch state through bounded Android callbacks or submit on/off. Unknown and unavailable are explicit. Submission does not claim physical light verification.

MCP: [`dikciz_torch_control`](command-reference.md#dikciz_torch_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.torchControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.torchControl.action.status` | action=status | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.torchControl.action.on` | action=on | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.torchControl.action.off` | action=off | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tsnetSet

Set embedded tsnet node enabled/hostname/tags. Sensitive and owner-only when enrolled; enabling an unenrolled node is phone-only. There is deliberately no auth-key field: enrolment happens on the phone. Status is dikciz_tsnet_status (diagnostics.read).

MCP: [`dikciz_tsnet_set`](command-reference.md#dikciz_tsnet_set). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tsnetSet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## tsnetStatus

Embedded tsnet node status: enabled/compiledIn/supportedAbi/enrolled/running, hostname, tags, fqdn, IPs, certDomains, certReady/certError/prewarmState, handshake errors, lastError and lastStartError, and a bounded redacted log tail. The auth URL is never returned. diagnostics.read; works in safe mode. healthy requires running and certReady.

MCP: [`dikciz_tsnet_status`](command-reference.md#dikciz_tsnet_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.tsnetStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## uiDump

Read the current semantic launcher UI tree.

MCP: [`dikciz_ui_dump`](command-reference.md#dikciz_ui_dump). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.uiDump` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## undoApply

Apply one undo entry. Requires confirm=true and expectedCurrentRevision (mandatory CAS: the structural revision you previewed against). The undo is itself journaled, so it can be undone. Restoring scripts/automation/unknown namespaces requires owner or config authority. Restored units stay inactive unless already pinned. Privileged-domain entries restore through the forward operation's gate, enrolment, selector, policy, confirmation and cap checks and are refused in safe mode. Explicit command.undoApply grant only.

MCP: [`dikciz_undo_apply`](command-reference.md#dikciz_undo_apply). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.undoApply` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## undoList

List undo journal entries (metadata only, never documents), including privileged-domain (Shizuku facade) entries. Non-owners see only their own entries; the owner sees all. Includes per-partition evicted counts so lost history is visible. Explicit command.undoList grant only.

MCP: [`dikciz_undo_list`](command-reference.md#dikciz_undo_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.undoList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## undoPreview

Preview restoring one undo entry: structural config diff from current to the pre-image, appliesCleanly/diverged, and the partial-scope notes (runtime state, provider bindings, assets and activations are not restored). Privileged-domain entries preview through the Shizuku gate and enrolment checks and report mayApply. Explicit command.undoPreview grant only.

MCP: [`dikciz_undo_preview`](command-reference.md#dikciz_undo_preview). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.undoPreview` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## updateCheck

Check the owner-configured release source (GitHub releases API or JSON manifest, https, phone-configured) for a newer Frecency version. Check only: never downloads or installs. Returns current, latest, updateAvailable, releaseUrl and apkSha256 when the source publishes one; verify the digest before installing through the existing apkInstall flow. Explicit grant only (network egress).

MCP: [`dikciz_update_check`](command-reference.md#dikciz_update_check). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.updateCheck` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## usageAnalytics

Aggregate per-package usage over windowDays (default: configured frecency window): launches (derived from activity-resumed events), foregroundMinutes, lastUsedAt, activeDays, firstInstallTime, and trend versus the previous equal window (compareWindowDays defaults to windowDays). One row per package. Totals cover caller-visible packages before the unusedSinceDays filter (entryCount is the filtered count). Aggregates only: no raw usage events, and non-owner callers get day-coarsened lastUsedAt and firstInstallTime. unusedSinceDays keeps only apps not used for at least that many days (never-used included), with last-used known over max(windowDays, unusedSinceDays). Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.usageAnalytics or apps.read.v3.

MCP: [`dikciz_usage_analytics`](command-reference.md#dikciz_usage_analytics). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.usageAnalytics` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## usbDevices

List attached USB host devices and per-device access. Does not request USB permission or transfer bytes.

MCP: [`dikciz_usb_devices`](command-reference.md#dikciz_usb_devices). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.usbDevices` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## usbRequestAccess

Request Android owner approval for one currently attached USB-host device. Poll usbDevices.permissionGranted, then retry explicitly. Access expires when the device disconnects.

MCP: [`dikciz_usb_request_access`](command-reference.md#dikciz_usb_request_access). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.usbRequestAccess` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## usbTransfer

Perform one bounded USB control or bulk transfer using owner-granted access. Use descriptors from usbDevices. Select length for input or dataBase64 for output. Connections and claimed interfaces are always released. Failed writes can have partial effects; do not retry automatically.

MCP: [`dikciz_usb_transfer`](command-reference.md#dikciz_usb_transfer). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.usbTransfer` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.usbTransfer.kind.control` | kind=control | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.usbTransfer.kind.bulk` | kind=bulk | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## ussdRequest

Send one complete numeric star/hash USSD code through Android TelephonyManager and observe its carrier response. Requires CALL_PHONE. Optional subscriptionId defaults to the voice SIM. USSD can change carrier services or incur charges. Timeout/interruption cannot cancel network work; do not repeat an uncertain request automatically. Use jobStart for reconnectable duplicate-protected submission.

MCP: [`dikciz_ussd_request`](command-reference.md#dikciz_ussd_request). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.ussdRequest` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## verifiedAction

Execute one allowlisted inner command (launcher mutations, appAction launch/appInfo, selectPage, tap/longPress/setText/scroll, accessibilityAction, notificationManage; intent owner-only) through the full grant pipeline under your actor, then poll a postcondition (foregroundPackage, launcherPage, semanticNodePresent/Absent, accessibilityNodePresent, notificationAbsent, configRevision, deviceState, packageInstalled/Absent) until it holds or timeoutMilliseconds expires. Result state is verified, unverified (observed only through a coarse/unavailable source, never claimed as proof), timeout with last observed state, or action_failed. Input injection is presence-gated: denied while keyguard-locked or phone-in-hand high confidence. Needs explicit command.verifiedAction plus the inner command and postcondition read grants; no bundle includes it.

MCP: [`dikciz_verified_action`](command-reference.md#dikciz_verified_action). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.verifiedAction` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## vibrationControl

Discover vibrator and predefined-effect support; submit a bounded pulse, waveform, predefined effect or cancellation. Android settings may suppress physical vibration.

MCP: [`dikciz_vibration_control`](command-reference.md#dikciz_vibration_control). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.vibrationControl` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.vibrationControl.action.status` | action=status | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.vibrationControl.action.vibrate` | action=vibrate | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.vibrationControl.action.waveform` | action=waveform | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.vibrationControl.action.effect` | action=effect | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.vibrationControl.action.cancel` | action=cancel | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## waitFor

Wait up to a bounded interval for one semantic ID to appear in the launcher snapshot.

MCP: [`dikciz_wait_for`](command-reference.md#dikciz_wait_for). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.waitFor` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wake

Wake the screen with a bounded wake lease and report screen_on only when verified, otherwise wake_requested. Rate-limited. Explicit command.wake grant only.

MCP: [`dikciz_wake`](command-reference.md#dikciz_wake). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wake` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetGet

Read one widget by its stable H/V widget address.

MCP: [`dikciz_widget_get`](command-reference.md#dikciz_widget_get). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetGet` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetManage

Widget structure management by widgetAddress from dikciz_home_get or dikciz_widget_get. action delete: confirm true; provider widgets release their appWidgetId; the echoed title is null for a hidden placed app/provider widget without hidden authority. action patch: at least one of title, enabled, locked, style (object, or null to clear the override), component (app widgets only: retarget), displayStyle (app only: iconLabel, button, buttonIconLabel), components (appGroup only: 1 to 32 unique components in display order). Title patch also renames provider widgets. Fields invalid for the widget type are rejected. action saveToLibrary: HTML widgets only, packageId names the template; replacing an existing package needs confirm true. A locked page or widget refuses delete and patch, except a patch whose only field is locked false. Blocked in safe mode.

MCP: [`dikciz_widget_manage`](command-reference.md#dikciz_widget_manage). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetManage` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.widgetManage.action.delete` | action=delete | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.widgetManage.action.patch` | action=patch | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.widgetManage.action.saveToLibrary` | action=saveToLibrary | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetMove

Move one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

MCP: [`dikciz_widget_move`](command-reference.md#dikciz_widget_move). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetMove` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## widgetResize

Resize one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

MCP: [`dikciz_widget_resize`](command-reference.md#dikciz_widget_resize). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.widgetResize` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiConnectionStart

Request an owner-approved local-only Wi-Fi connection and retain its callback. Android may reject or time out. Poll wifiConnectionStatus. A returned networkHandle identifies this process-scoped network; the phone's default internet route is not changed. Start with Frecency foreground.

MCP: [`dikciz_wifi_connection_start`](command-reference.md#dikciz_wifi_connection_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiConnectionStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiConnectionStart.security.open` | security=open | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiConnectionStart.security.wpa2` | security=wpa2 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiConnectionStart.security.wpa3` | security=wpa3 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiConnectionStatus

Read actual callback state for a network request or Android save approval; does not connect.

MCP: [`dikciz_wifi_connection_status`](command-reference.md#dikciz_wifi_connection_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiConnectionStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiConnectionStop

Release the exact local network request; does not remove saved Wi-Fi networks.

MCP: [`dikciz_wifi_connection_stop`](command-reference.md#dikciz_wifi_connection_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiConnectionStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiConnectionsList

List retained local network/hotspot requests with pagination. Hotspot credentials require full owner access or this explicit command grant.

MCP: [`dikciz_wifi_connections_list`](command-reference.md#dikciz_wifi_connections_list). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiConnectionsList` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiHotspotStart

Start a bounded Android local-only hotspot while foreground. Android selects SSID/passphrase and can reject the request. Poll wifiHotspotStatus. This does not enable cellular internet tethering, which ordinary apps cannot silently control.

MCP: [`dikciz_wifi_hotspot_start`](command-reference.md#dikciz_wifi_hotspot_start). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiHotspotStart` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiHotspotStatus

Read retained local-only hotspot state and credentials with full owner access or this explicit command grant. Starting requires wifiHotspotStart.

MCP: [`dikciz_wifi_hotspot_status`](command-reference.md#dikciz_wifi_hotspot_status). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiHotspotStatus` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiHotspotStop

Close an exact local-only hotspot reservation.

MCP: [`dikciz_wifi_hotspot_stop`](command-reference.md#dikciz_wifi_hotspot_stop). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiHotspotStop` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiNetworksConfigure

Suggest a Wi-Fi network, remove this app's suggestions by SSID, or ask Android to save a network. Suggestions are not saved networks and never prove a connection. save requires owner approval and exposes its result through wifiConnectionStatus. Credentials are not logged or stored in public configuration.

MCP: [`dikciz_wifi_networks_configure`](command-reference.md#dikciz_wifi_networks_configure). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiNetworksConfigure` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.suggest` | action=suggest | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.removeSuggestion` | action=removeSuggestion | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.save` | action=save | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.security.open` | security=open | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.security.wpa2` | security=wpa2 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.security.wpa3` | security=wpa3 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.suggest.security.open` | action=suggest, security=open | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.suggest.security.wpa2` | action=suggest, security=wpa2 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.suggest.security.wpa3` | action=suggest, security=wpa3 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.removeSuggestion.security.open` | action=removeSuggestion, security=open | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.removeSuggestion.security.wpa2` | action=removeSuggestion, security=wpa2 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.removeSuggestion.security.wpa3` | action=removeSuggestion, security=wpa3 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.save.security.open` | action=save, security=open | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.save.security.wpa2` | action=save, security=wpa2 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |
| `command.wifiNetworksConfigure.action.save.security.wpa3` | action=save, security=wpa3 | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiScan

Request an Android Wi-Fi scan, wait for an updated-results broadcast and return the paginated cache with per-result freshness. Android can throttle or reject scans. Completion broadcasts are global, not caller-specific. Timeout releases the receiver but cannot cancel the platform scan. Fine location and enabled location services are required.

MCP: [`dikciz_wifi_scan`](command-reference.md#dikciz_wifi_scan). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiScan` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## wifiScanResults

Read cached Wi-Fi scan results with Android timestamps. Requires location access; does not initiate a scan or connect.

MCP: [`dikciz_wifi_scan_results`](command-reference.md#dikciz_wifi_scan_results). The linked reference contains required and optional parameters, full nested schemas and language invocation patterns.

| Grant | Exact selectors | Definition |
| --- | --- | --- |
| `command.wifiScanResults` | All accepted arguments | Allows this command with the listed explicit selectors; other arguments retain the command's validation and documented scope. |

## Restrictions and errors

Missing grants return remote_permission_denied. Unknown/duplicate grants return validation_failed. Invalid credentials fail authentication. Token expiry, enabled state, rotation, revocation, rolling request limits and exact SMS address restrictions are separate checks; see [token administration](remote-access-tokens.md). A previously accepted effect cannot be recalled by revoking a token.

The picker searches grant IDs, titles and descriptions without dropping checked items. Common feature grants appear first; Show command permissions reveals the operation catalogue. Search also finds command grants directly. Review both the command definition and the Android access it needs before granting it.
