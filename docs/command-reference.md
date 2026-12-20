---
title: "Command reference"
description: "Look up every discovered MCP tool and ordinary command, with complete input schemas, parameters, defaults, bounds and language invocations."
permalink: /command-reference/
nav_order: 3
parent: "Remote control"
---

# Command reference

<!-- Regenerate with make dikciz-command-docs from captured tools/list discovery. -->

This reference contains 193 discovered MCP tools and their complete input schemas. Discovery from the installed build is authoritative. Transport-independent procedures, Android permissions and results are described in the [automation guide](automation-control.md), [documentation index](index.md) and focused task guides. MCP tools use the same ordinary commands as HTTP, WebSocket and HTML widgets. The [developer manual](developer-manual.md) defines runtimes, results and the task-guide index. [JavaScript](javascript-api.md), [typed actions](typed-actions.md) and [token permissions](token-permissions.md) provide the language and authorization contracts.

Schemas include nested fields, required values, defaults and bounds. autoRequestPermissions requests owner review; it never grants access or retries the operation. Inspect returned state and errors before continuing.

## Command index

| Ordinary command | MCP tool |
| --- | --- |
| [`accessibilityAction`](#frecency_accessibility_action) | [`frecency_accessibility_action`](#frecency_accessibility_action) |
| [`accessibilityGesture`](#frecency_accessibility_gesture) | [`frecency_accessibility_gesture`](#frecency_accessibility_gesture) |
| [`accessibilityGlobalAction`](#frecency_accessibility_global_action) | [`frecency_accessibility_global_action`](#frecency_accessibility_global_action) |
| [`accessibilitySnapshot`](#frecency_accessibility_snapshot) | [`frecency_accessibility_snapshot`](#frecency_accessibility_snapshot) |
| [`activityCancel`](#frecency_activity_cancel) | [`frecency_activity_cancel`](#frecency_activity_cancel) |
| [`activityConfigure`](#frecency_activity_configure) | [`frecency_activity_configure`](#frecency_activity_configure) |
| [`activityRead`](#frecency_activity_read) | [`frecency_activity_read`](#frecency_activity_read) |
| [`addWidget`](#frecency_add_widget) | [`frecency_add_widget`](#frecency_add_widget) |
| [`agentCardManage`](#frecency_agent_card_manage) | [`frecency_agent_card_manage`](#frecency_agent_card_manage) |
| [`agentCardPost`](#frecency_agent_card_post) | [`frecency_agent_card_post`](#frecency_agent_card_post) |
| [`agentCardsList`](#frecency_agent_cards_list) | [`frecency_agent_cards_list`](#frecency_agent_cards_list) |
| [`agentCardsPolicy`](#frecency_agent_cards_policy) | [`frecency_agent_cards_policy`](#frecency_agent_cards_policy) |
| [`appAction`](#frecency_app_action) | [`frecency_app_action`](#frecency_app_action) |
| [`appArchive`](#frecency_app_archive) | [`frecency_app_archive`](#frecency_app_archive) |
| [`appCatalogue`](#frecency_app_catalogue) | [`frecency_app_catalogue`](#frecency_app_catalogue) |
| [`appIcon`](#frecency_app_icon) | [`frecency_app_icon`](#frecency_app_icon) |
| [`appShortcuts`](#frecency_app_shortcuts) | [`frecency_app_shortcuts`](#frecency_app_shortcuts) |
| [`appearanceGet`](#frecency_appearance_get) | [`frecency_appearance_get`](#frecency_appearance_get) |
| [`appearanceSet`](#frecency_appearance_set) | [`frecency_appearance_set`](#frecency_appearance_set) |
| [`automationDispatch`](#frecency_automation_dispatch) | [`frecency_automation_dispatch`](#frecency_automation_dispatch) |
| [`automationHistory`](#frecency_automation_history) | [`frecency_automation_history`](#frecency_automation_history) |
| [`automationHistoryEvent`](#frecency_automation_history_event) | [`frecency_automation_history_event`](#frecency_automation_history_event) |
| [`automationServiceSync`](#frecency_automation_service_sync) | [`frecency_automation_service_sync`](#frecency_automation_service_sync) |
| [`automationStatus`](#frecency_automation_status) | [`frecency_automation_status`](#frecency_automation_status) |
| [`backupCreate`](#frecency_backup_create) | [`frecency_backup_create`](#frecency_backup_create) |
| [`backupPreview`](#frecency_backup_preview) | [`frecency_backup_preview`](#frecency_backup_preview) |
| [`backupRestore`](#frecency_backup_restore) | [`frecency_backup_restore`](#frecency_backup_restore) |
| [`backupsList`](#frecency_backups_list) | [`frecency_backups_list`](#frecency_backups_list) |
| [`bridgesGet`](#frecency_bridges_get) | [`frecency_bridges_get`](#frecency_bridges_get) |
| [`bridgesUpdate`](#frecency_bridges_update) | [`frecency_bridges_update`](#frecency_bridges_update) |
| [`capabilities`](#frecency_capabilities) | [`frecency_capabilities`](#frecency_capabilities) |
| [`categoriesList`](#frecency_categories_list) | [`frecency_categories_list`](#frecency_categories_list) |
| [`categoryManage`](#frecency_category_manage) | [`frecency_category_manage`](#frecency_category_manage) |
| [`categorySuggest`](#frecency_category_suggest) | [`frecency_category_suggest`](#frecency_category_suggest) |
| [`chromeGet`](#frecency_chrome_get) | [`frecency_chrome_get`](#frecency_chrome_get) |
| [`chromeSet`](#frecency_chrome_set) | [`frecency_chrome_set`](#frecency_chrome_set) |
| [`configDiff`](#frecency_config_diff) | [`frecency_config_diff`](#frecency_config_diff) |
| [`configGet`](#frecency_config_get) | [`frecency_config_get`](#frecency_config_get) |
| [`configReplace`](#frecency_config_replace) | [`frecency_config_replace`](#frecency_config_replace) |
| [`reset`](#frecency_config_reset) | [`frecency_config_reset`](#frecency_config_reset) |
| [`configSeed`](#frecency_config_seed) | [`frecency_config_seed`](#frecency_config_seed) |
| [`configValidate`](#frecency_config_validate) | [`frecency_config_validate`](#frecency_config_validate) |
| [`contentBatch`](#frecency_content_batch) | [`frecency_content_batch`](#frecency_content_batch) |
| [`contentQuery`](#frecency_content_query) | [`frecency_content_query`](#frecency_content_query) |
| [`contentWrite`](#frecency_content_write) | [`frecency_content_write`](#frecency_content_write) |
| [`controlPortsGet`](#frecency_control_ports_get) | [`frecency_control_ports_get`](#frecency_control_ports_get) |
| [`controlPortsSet`](#frecency_control_ports_set) | [`frecency_control_ports_set`](#frecency_control_ports_set) |
| [`controlStatus`](#frecency_control_status) | [`frecency_control_status`](#frecency_control_status) |
| [`crashLogs`](#frecency_crash_logs) | [`frecency_crash_logs`](#frecency_crash_logs) |
| [`dataProjection`](#frecency_data_projection) | [`frecency_data_projection`](#frecency_data_projection) |
| [`dataSurfaceGet`](#frecency_data_surface_get) | [`frecency_data_surface_get`](#frecency_data_surface_get) |
| [`dataSurfaceUpdate`](#frecency_data_surface_update) | [`frecency_data_surface_update`](#frecency_data_surface_update) |
| [`deviceInfo`](#frecency_device_info) | [`frecency_device_info`](#frecency_device_info) |
| [`deviceState`](#frecency_device_state) | [`frecency_device_state`](#frecency_device_state) |
| [`diagnostics`](#frecency_diagnostics) | [`frecency_diagnostics`](#frecency_diagnostics) |
| [`diagnosticsBundle`](#frecency_diagnostics_bundle) | [`frecency_diagnostics_bundle`](#frecency_diagnostics_bundle) |
| [`displayScreenshot`](#frecency_display_screenshot) | [`frecency_display_screenshot`](#frecency_display_screenshot) |
| [`dndGet`](#frecency_dnd_get) | [`frecency_dnd_get`](#frecency_dnd_get) |
| [`dndSet`](#frecency_dnd_set) | [`frecency_dnd_set`](#frecency_dnd_set) |
| [`eventConsumerAck`](#frecency_event_consumer_ack) | [`frecency_event_consumer_ack`](#frecency_event_consumer_ack) |
| [`eventConsumerForget`](#frecency_event_consumer_forget) | [`frecency_event_consumer_forget`](#frecency_event_consumer_forget) |
| [`eventConsumerRead`](#frecency_event_consumer_read) | [`frecency_event_consumer_read`](#frecency_event_consumer_read) |
| [`eventConsumersList`](#frecency_event_consumers_list) | [`frecency_event_consumers_list`](#frecency_event_consumers_list) |
| [`eventJournalConfigure`](#frecency_event_journal_configure) | [`frecency_event_journal_configure`](#frecency_event_journal_configure) |
| [`eventJournalRead`](#frecency_event_journal_read) | [`frecency_event_journal_read`](#frecency_event_journal_read) |
| [`eventJournalStatus`](#frecency_event_journal_status) | [`frecency_event_journal_status`](#frecency_event_journal_status) |
| [`fileIndexRebuild`](#frecency_file_index_rebuild) | [`frecency_file_index_rebuild`](#frecency_file_index_rebuild) |
| [`fileIndexStatus`](#frecency_file_index_status) | [`frecency_file_index_status`](#frecency_file_index_status) |
| [`fileList`](#frecency_file_list) | [`frecency_file_list`](#frecency_file_list) |
| [`fileManage`](#frecency_file_manage) | [`frecency_file_manage`](#frecency_file_manage) |
| [`fileMkdir`](#frecency_file_mkdir) | [`frecency_file_mkdir`](#frecency_file_mkdir) |
| [`fileRead`](#frecency_file_read) | [`frecency_file_read`](#frecency_file_read) |
| [`fileWrite`](#frecency_file_write) | [`frecency_file_write`](#frecency_file_write) |
| [`find`](#frecency_find) | [`frecency_find`](#frecency_find) |
| [`frecencyExplain`](#frecency_frecency_explain) | [`frecency_frecency_explain`](#frecency_frecency_explain) |
| [`frecencyGet`](#frecency_frecency_get) | [`frecency_frecency_get`](#frecency_frecency_get) |
| [`frecencyUpdate`](#frecency_frecency_update) | [`frecency_frecency_update`](#frecency_frecency_update) |
| [`gesturesGet`](#frecency_gestures_get) | [`frecency_gestures_get`](#frecency_gestures_get) |
| [`gesturesUpdate`](#frecency_gestures_update) | [`frecency_gestures_update`](#frecency_gestures_update) |
| [`gridSet`](#frecency_grid_set) | [`frecency_grid_set`](#frecency_grid_set) |
| [`homeGet`](#frecency_home_get) | [`frecency_home_get`](#frecency_home_get) |
| [`htmlWidgetRendererCrash`](#frecency_html_widget_renderer_crash) | [`frecency_html_widget_renderer_crash`](#frecency_html_widget_renderer_crash) |
| [`intent`](#frecency_intent) | [`frecency_intent`](#frecency_intent) |
| [`intentCatalogue`](#frecency_intent_catalogue) | [`frecency_intent_catalogue`](#frecency_intent_catalogue) |
| [`intentTyped`](#frecency_intent_typed) | [`frecency_intent_typed`](#frecency_intent_typed) |
| [`jobCancel`](#frecency_job_cancel) | [`frecency_job_cancel`](#frecency_job_cancel) |
| [`jobStart`](#frecency_job_start) | [`frecency_job_start`](#frecency_job_start) |
| [`jobStatus`](#frecency_job_status) | [`frecency_job_status`](#frecency_job_status) |
| [`jobsList`](#frecency_jobs_list) | [`frecency_jobs_list`](#frecency_jobs_list) |
| [`launchApp`](#frecency_launch_app) | [`frecency_launch_app`](#frecency_launch_app) |
| [`launcherCatalogue`](#frecency_launcher_catalogue) | [`frecency_launcher_catalogue`](#frecency_launcher_catalogue) |
| [`launcherHandoff`](#frecency_launcher_handoff) | [`frecency_launcher_handoff`](#frecency_launcher_handoff) |
| [`launcherLogsTail`](#frecency_launcher_logs_tail) | [`frecency_launcher_logs_tail`](#frecency_launcher_logs_tail) |
| [`layoutApply`](#frecency_layout_apply) | [`frecency_layout_apply`](#frecency_layout_apply) |
| [`lifecycleStatus`](#frecency_lifecycle_status) | [`frecency_lifecycle_status`](#frecency_lifecycle_status) |
| [`limitsGet`](#frecency_limits_get) | [`frecency_limits_get`](#frecency_limits_get) |
| [`limitsSet`](#frecency_limits_set) | [`frecency_limits_set`](#frecency_limits_set) |
| [`listenerHeal`](#frecency_listener_heal) | [`frecency_listener_heal`](#frecency_listener_heal) |
| [`listenerKeepaliveGet`](#frecency_listener_keepalive_get) | [`frecency_listener_keepalive_get`](#frecency_listener_keepalive_get) |
| [`listenerKeepaliveSet`](#frecency_listener_keepalive_set) | [`frecency_listener_keepalive_set`](#frecency_listener_keepalive_set) |
| [`listenerStatus`](#frecency_listener_status) | [`frecency_listener_status`](#frecency_listener_status) |
| [`loggingGet`](#frecency_logging_get) | [`frecency_logging_get`](#frecency_logging_get) |
| [`loggingSet`](#frecency_logging_set) | [`frecency_logging_set`](#frecency_logging_set) |
| [`longPress`](#frecency_long_press) | [`frecency_long_press`](#frecency_long_press) |
| [`museOpen`](#frecency_muse_open) | [`frecency_muse_open`](#frecency_muse_open) |
| [`museStatus`](#frecency_muse_status) | [`frecency_muse_status`](#frecency_muse_status) |
| [`nativeDataStatus`](#frecency_native_data_status) | [`frecency_native_data_status`](#frecency_native_data_status) |
| [`notificationManage`](#frecency_notification_manage) | [`frecency_notification_manage`](#frecency_notification_manage) |
| [`notificationsImportant`](#frecency_notifications_important) | [`frecency_notifications_important`](#frecency_notifications_important) |
| [`notificationsList`](#frecency_notifications_list) | [`frecency_notifications_list`](#frecency_notifications_list) |
| [`openAutomationSetup`](#frecency_open_automation_setup) | [`frecency_open_automation_setup`](#frecency_open_automation_setup) |
| [`ownShortcutsPublish`](#frecency_own_shortcuts_publish) | [`frecency_own_shortcuts_publish`](#frecency_own_shortcuts_publish) |
| [`packageInfo`](#frecency_package_info) | [`frecency_package_info`](#frecency_package_info) |
| [`pageManage`](#frecency_page_manage) | [`frecency_page_manage`](#frecency_page_manage) |
| [`policyConfirm`](#frecency_policy_confirm) | [`frecency_policy_confirm`](#frecency_policy_confirm) |
| [`policyGet`](#frecency_policy_get) | [`frecency_policy_get`](#frecency_policy_get) |
| [`policySimulate`](#frecency_policy_simulate) | [`frecency_policy_simulate`](#frecency_policy_simulate) |
| [`policyUpdate`](#frecency_policy_update) | [`frecency_policy_update`](#frecency_policy_update) |
| [`policyValidate`](#frecency_policy_validate) | [`frecency_policy_validate`](#frecency_policy_validate) |
| [`privilegedGet`](#frecency_privileged_get) | [`frecency_privileged_get`](#frecency_privileged_get) |
| [`privilegedUpdate`](#frecency_privileged_update) | [`frecency_privileged_update`](#frecency_privileged_update) |
| [`profileSwitch`](#frecency_profile_switch) | [`frecency_profile_switch`](#frecency_profile_switch) |
| [`profilesList`](#frecency_profiles_list) | [`frecency_profiles_list`](#frecency_profiles_list) |
| [`profilesUpdate`](#frecency_profiles_update) | [`frecency_profiles_update`](#frecency_profiles_update) |
| [`providerCatalogue`](#frecency_provider_catalogue) | [`frecency_provider_catalogue`](#frecency_provider_catalogue) |
| [`providerManage`](#frecency_provider_manage) | [`frecency_provider_manage`](#frecency_provider_manage) |
| [`remoteAccessInfo`](#frecency_remote_access_info) | [`frecency_remote_access_info`](#frecency_remote_access_info) |
| [`remoteAuthDisable`](#frecency_remote_auth_disable) | [`frecency_remote_auth_disable`](#frecency_remote_auth_disable) |
| [`remoteAuthEnable`](#frecency_remote_auth_enable) | [`frecency_remote_auth_enable`](#frecency_remote_auth_enable) |
| [`remoteAuthStatus`](#frecency_remote_auth_status) | [`frecency_remote_auth_status`](#frecency_remote_auth_status) |
| [`remoteTokens`](#frecency_remote_tokens) | [`frecency_remote_tokens`](#frecency_remote_tokens) |
| [`requestDeviceAccess`](#frecency_request_device_access) | [`frecency_request_device_access`](#frecency_request_device_access) |
| [`resourceControl`](#frecency_resource_control) | [`frecency_resource_control`](#frecency_resource_control) |
| [`resourceUsage`](#frecency_resource_usage) | [`frecency_resource_usage`](#frecency_resource_usage) |
| [`restart`](#frecency_restart) | [`frecency_restart`](#frecency_restart) |
| [`roleRequest`](#frecency_role_request) | [`frecency_role_request`](#frecency_role_request) |
| [`rolesList`](#frecency_roles_list) | [`frecency_roles_list`](#frecency_roles_list) |
| [`screenshot`](#frecency_screenshot) | [`frecency_screenshot`](#frecency_screenshot) |
| [`scrollBy`](#frecency_scroll_by) | [`frecency_scroll_by`](#frecency_scroll_by) |
| [`scrollTo`](#frecency_scroll_to) | [`frecency_scroll_to`](#frecency_scroll_to) |
| [`searchCollections`](#frecency_search_collections) | [`frecency_search_collections`](#frecency_search_collections) |
| [`searchIndex`](#frecency_search_index) | [`frecency_search_index`](#frecency_search_index) |
| [`searchProviderExecute`](#frecency_search_provider_execute) | [`frecency_search_provider_execute`](#frecency_search_provider_execute) |
| [`searchProvidersGet`](#frecency_search_providers_get) | [`frecency_search_providers_get`](#frecency_search_providers_get) |
| [`searchProvidersQuery`](#frecency_search_providers_query) | [`frecency_search_providers_query`](#frecency_search_providers_query) |
| [`searchProvidersUpdate`](#frecency_search_providers_update) | [`frecency_search_providers_update`](#frecency_search_providers_update) |
| [`searchQuery`](#frecency_search_query) | [`frecency_search_query`](#frecency_search_query) |
| [`searchRead`](#frecency_search_read) | [`frecency_search_read`](#frecency_search_read) |
| [`selectPage`](#frecency_select_page) | [`frecency_select_page`](#frecency_select_page) |
| [`sequence`](#frecency_sequence) | [`frecency_sequence`](#frecency_sequence) |
| [`setText`](#frecency_set_text) | [`frecency_set_text`](#frecency_set_text) |
| [`shareInboxList`](#frecency_share_inbox_list) | [`frecency_share_inbox_list`](#frecency_share_inbox_list) |
| [`shareInboxManage`](#frecency_share_inbox_manage) | [`frecency_share_inbox_manage`](#frecency_share_inbox_manage) |
| [`shareSend`](#frecency_share_send) | [`frecency_share_send`](#frecency_share_send) |
| [`shell`](#frecency_shell) | [`frecency_shell`](#frecency_shell) |
| [`shellSessionForget`](#frecency_shell_session_forget) | [`frecency_shell_session_forget`](#frecency_shell_session_forget) |
| [`shellSessionRead`](#frecency_shell_session_read) | [`frecency_shell_session_read`](#frecency_shell_session_read) |
| [`shellSessionStart`](#frecency_shell_session_start) | [`frecency_shell_session_start`](#frecency_shell_session_start) |
| [`shellSessionStop`](#frecency_shell_session_stop) | [`frecency_shell_session_stop`](#frecency_shell_session_stop) |
| [`shellSessionsList`](#frecency_shell_sessions_list) | [`frecency_shell_sessions_list`](#frecency_shell_sessions_list) |
| [`shellStream`](#frecency_shell_stream) | [`frecency_shell_stream`](#frecency_shell_stream) |
| [`shellStreamStop`](#frecency_shell_stream_stop) | [`frecency_shell_stream_stop`](#frecency_shell_stream_stop) |
| [`shortcutLaunch`](#frecency_shortcut_launch) | [`frecency_shortcut_launch`](#frecency_shortcut_launch) |
| [`shortcutPin`](#frecency_shortcut_pin) | [`frecency_shortcut_pin`](#frecency_shortcut_pin) |
| [`snapshot`](#frecency_snapshot) | [`frecency_snapshot`](#frecency_snapshot) |
| [`stateDiff`](#frecency_state_diff) | [`frecency_state_diff`](#frecency_state_diff) |
| [`stateSnapshot`](#frecency_state_snapshot) | [`frecency_state_snapshot`](#frecency_state_snapshot) |
| [`tap`](#frecency_tap) | [`frecency_tap`](#frecency_tap) |
| [`taskerDelete`](#frecency_tasker_delete) | [`frecency_tasker_delete`](#frecency_tasker_delete) |
| [`taskerExport`](#frecency_tasker_export) | [`frecency_tasker_export`](#frecency_tasker_export) |
| [`taskerGet`](#frecency_tasker_get) | [`frecency_tasker_get`](#frecency_tasker_get) |
| [`taskerImport`](#frecency_tasker_import) | [`frecency_tasker_import`](#frecency_tasker_import) |
| [`taskerList`](#frecency_tasker_list) | [`frecency_tasker_list`](#frecency_tasker_list) |
| [`taskerPut`](#frecency_tasker_put) | [`frecency_tasker_put`](#frecency_tasker_put) |
| [`taskerRun`](#frecency_tasker_run) | [`frecency_tasker_run`](#frecency_tasker_run) |
| [`taskerStatus`](#frecency_tasker_status) | [`frecency_tasker_status`](#frecency_tasker_status) |
| [`termuxRun`](#frecency_termux_run) | [`frecency_termux_run`](#frecency_termux_run) |
| [`termuxStatus`](#frecency_termux_status) | [`frecency_termux_status`](#frecency_termux_status) |
| [`themeApply`](#frecency_theme_apply) | [`frecency_theme_apply`](#frecency_theme_apply) |
| [`tokenLifecycle`](#frecency_token_lifecycle) | [`frecency_token_lifecycle`](#frecency_token_lifecycle) |
| [`tsnetSet`](#frecency_tsnet_set) | [`frecency_tsnet_set`](#frecency_tsnet_set) |
| [`tsnetStatus`](#frecency_tsnet_status) | [`frecency_tsnet_status`](#frecency_tsnet_status) |
| [`uiDump`](#frecency_ui_dump) | [`frecency_ui_dump`](#frecency_ui_dump) |
| [`undoApply`](#frecency_undo_apply) | [`frecency_undo_apply`](#frecency_undo_apply) |
| [`undoList`](#frecency_undo_list) | [`frecency_undo_list`](#frecency_undo_list) |
| [`undoPreview`](#frecency_undo_preview) | [`frecency_undo_preview`](#frecency_undo_preview) |
| [`usageAnalytics`](#frecency_usage_analytics) | [`frecency_usage_analytics`](#frecency_usage_analytics) |
| [`verifiedAction`](#frecency_verified_action) | [`frecency_verified_action`](#frecency_verified_action) |
| [`waitFor`](#frecency_wait_for) | [`frecency_wait_for`](#frecency_wait_for) |
| [`widgetGet`](#frecency_widget_get) | [`frecency_widget_get`](#frecency_widget_get) |
| [`widgetManage`](#frecency_widget_manage) | [`frecency_widget_manage`](#frecency_widget_manage) |
| [`widgetMove`](#frecency_widget_move) | [`frecency_widget_move`](#frecency_widget_move) |
| [`widgetResize`](#frecency_widget_resize) | [`frecency_widget_resize`](#frecency_widget_resize) |

## frecency_accessibility_action

Run one supported action on a node from an unexpired accessibility snapshot.

Ordinary command: `accessibilityAction`. [Token scope definitions](token-permissions.md#accessibilityaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("accessibilityAction", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | Node action from the snapshot. Copy and paste use the Android clipboard and require a focused node. {"enum": ["click", "longClick", "focus", "clearFocus", "scrollForward", "scrollBackward", "setText", "select", "copy", "paste"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `nodeId` | Yes | `string` | `Not declared` | Node ID from the same accessibility snapshot. {"maxLength": 128} |
| `snapshotId` | Yes | `string` | `Not declared` | Opaque snapshot ID returned by frecency_accessibility_snapshot. {"maxLength": 36} |
| `text` | No | `string` | `Not declared` | Required only for setText. Omit for every other action. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "Node action from the snapshot. Copy and paste use the Android clipboard and require a focused node.",
      "enum": [
        "click",
        "longClick",
        "focus",
        "clearFocus",
        "scrollForward",
        "scrollBackward",
        "setText",
        "select",
        "copy",
        "paste"
      ],
      "maxLength": 32,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "nodeId": {
      "description": "Node ID from the same accessibility snapshot.",
      "maxLength": 128,
      "type": "string"
    },
    "snapshotId": {
      "description": "Opaque snapshot ID returned by frecency_accessibility_snapshot.",
      "maxLength": 36,
      "type": "string"
    },
    "text": {
      "description": "Required only for setText. Omit for every other action.",
      "maxLength": 8192,
      "type": "string"
    }
  },
  "required": [
    "snapshotId",
    "nodeId",
    "action"
  ],
  "type": "object"
}
```

## frecency_accessibility_gesture

Perform one accessibility gesture (tap, hold, doubleTap, swipe, twoFingerSwipe) against an unexpired accessibility snapshot. Explicit per-gesture selector grant only; ui.control does not include gestures. Requires the owner to have enabled Frecency in Android Accessibility settings and the phone-only second gate in Privileged settings.

Ordinary command: `accessibilityGesture`. [Token scope definitions](token-permissions.md#accessibilitygesture). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("accessibilityGesture", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `durationMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 10000, "minimum": 1} |
| `endX` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `endY` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `gesture` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["tap", "hold", "doubleTap", "swipe", "twoFingerSwipe"], "maxLength": 64} |
| `humanize` | No | `boolean` | `Not declared` | See the complete schema below. |
| `secondEndX` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `secondEndY` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `secondStartX` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `secondStartY` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `snapshotId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `startX` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `startY` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `targetHeight` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 1} |
| `targetWidth` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 1} |
| `x` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |
| `y` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "durationMilliseconds": {
      "maximum": 10000,
      "minimum": 1,
      "type": "integer"
    },
    "endX": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "endY": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "gesture": {
      "enum": [
        "tap",
        "hold",
        "doubleTap",
        "swipe",
        "twoFingerSwipe"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "humanize": {
      "type": "boolean"
    },
    "secondEndX": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "secondEndY": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "secondStartX": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "secondStartY": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "snapshotId": {
      "maxLength": 128,
      "type": "string"
    },
    "startX": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "startY": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "targetHeight": {
      "maximum": 100000,
      "minimum": 1,
      "type": "integer"
    },
    "targetWidth": {
      "maximum": 100000,
      "minimum": 1,
      "type": "integer"
    },
    "x": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "y": {
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [
    "snapshotId",
    "gesture"
  ],
  "type": "object"
}
```

## frecency_accessibility_global_action

Perform one accessibility global action (back, home, recents, notifications, quickSettings, lockScreen, takeScreenshot). Explicit per-action selector grant only; lockScreen and takeScreenshot are never in any bundle, and ui.control does not include global actions. takeScreenshot triggers the system screenshot only; no image is returned. Requires Android accessibility enable plus the phone-only second gate.

Ordinary command: `accessibilityGlobalAction`. [Token scope definitions](token-permissions.md#accessibilityglobalaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("accessibilityGlobalAction", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["back", "home", "recents", "notifications", "quickSettings", "lockScreen", "takeScreenshot"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "back",
        "home",
        "recents",
        "notifications",
        "quickSettings",
        "lockScreen",
        "takeScreenshot"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_accessibility_snapshot

Read a bounded snapshot of the active Android accessibility tree. The owner must first enable Frecency cross-app automation in Android Accessibility settings.

Ordinary command: `accessibilitySnapshot`. [Token scope definitions](token-permissions.md#accessibilitysnapshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("accessibilitySnapshot", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_activity_cancel

Request best-effort thread interruption of one running activity. Does not roll back completed effects or prove Android stopped work. Poll activityRead. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `activityCancel`. [Token scope definitions](token-permissions.md#activitycancel). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("activityCancel", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `activityId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "activityId": {
      "maxLength": 36,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [
    "activityId"
  ],
  "type": "object"
}
```

## frecency_activity_configure

Configure audit retention (retentionDays 1..90, maximumRecords 100..100000) and optionally rotate audit keys (new digest epoch; old chain keys retained for verification). Owner-only even for explicit-grant holders. Explicit command.activityConfigure grant only.

Ordinary command: `activityConfigure`. [Token scope definitions](token-permissions.md#activityconfigure). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("activityConfigure", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `maximumRecords` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100000, "minimum": 100} |
| `retentionDays` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 90, "minimum": 1} |
| `rotateAuditKeys` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "maximumRecords": {
      "maximum": 100000,
      "minimum": 100,
      "type": "integer"
    },
    "retentionDays": {
      "maximum": 90,
      "minimum": 1,
      "type": "integer"
    },
    "rotateAuditKeys": {
      "default": false,
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_activity_read

Read persistent command metadata without arguments or payloads, joined with audit fields (argumentsDigest, digestEpoch, authorizedBy, parentActivityId, seq/prevHash/rowHash, auditKind) when available. Filters: actor, outcome, command, since/until epoch milliseconds, mutatingOnly. Denied attempts coalesce per minute window into chained summaries plus live aggregates flagged unfinalised. Every response carries the audit chain head and prune checkpoint; verifyChain=true verifies the returned page plus checkpoint continuity. Retention is configurable with activityConfigure (default 7 days / 10000 records). Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `activityRead`. [Token scope definitions](token-permissions.md#activityread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("activityRead", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `actor` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `command` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `mutatingOnly` | No | `boolean` | `false` | See the complete schema below. |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |
| `outcome` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 32} |
| `since` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0} |
| `until` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0} |
| `verifyChain` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "actor": {
      "maxLength": 80,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "command": {
      "maxLength": 64,
      "type": "string"
    },
    "limit": {
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "mutatingOnly": {
      "default": false,
      "type": "boolean"
    },
    "offset": {
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    },
    "outcome": {
      "maxLength": 32,
      "type": "string"
    },
    "since": {
      "minimum": 0,
      "type": "integer"
    },
    "until": {
      "minimum": 0,
      "type": "integer"
    },
    "verifyChain": {
      "default": false,
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_add_widget

Place one new item in the first fitting free cells of pageId, or the selected page when omitted. For appGroup, pass components from frecency_app_catalogue and an optional title. For categories, the native full-page category widget renders every app category from frecency_categories_list (top-frecency row, category sections, Ungrouped, search; drag tiles between sections to edit membership) with an optional title; place it on its own page and resize with widgetManage size/options/topCount/showSearch. For html, packageId optionally instantiates a widget-library template from frecency_launcher_catalogue (source, height mode and default span come from the template; title overrides its title). Returns the saved address and cell. Rejects locked or full pages without writing.

Ordinary command: `addWidget`. [Token scope definitions](token-permissions.md#addwidget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("addWidget", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `components` | No | `array` | `Not declared` | Required for appGroup. Unique Android component strings from frecency_app_catalogue, in display order. {"maxItems": 32, "minItems": 1} |
| `packageId` | No | `string` | `Not declared` | Widget-library template package ID from frecency_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package. {"maxLength": 80} |
| `pageId` | No | `string` | `Not declared` | Stable Frecency page ID from frecency_snapshot. {"maxLength": 256} |
| `title` | No | `string` | `Not declared` | Optional appGroup/categories label. Omit it to use the default label. {"maxLength": 8192} |
| `widgetType` | Yes | `string` | `Not declared` | Item type to create: html, appGroup, suggestions (next-app suggestions widget, span-aware), or categories (full-page app-category widget rendering frecency_categories_list). {"enum": ["html", "appGroup", "suggestions", "categories"], "maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "components": {
      "description": "Required for appGroup. Unique Android component strings from frecency_app_catalogue, in display order.",
      "items": {
        "maxLength": 512,
        "type": "string"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array"
    },
    "packageId": {
      "description": "Widget-library template package ID from frecency_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package.",
      "maxLength": 80,
      "type": "string"
    },
    "pageId": {
      "description": "Stable Frecency page ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    },
    "title": {
      "description": "Optional appGroup/categories label. Omit it to use the default label.",
      "maxLength": 8192,
      "type": "string"
    },
    "widgetType": {
      "description": "Item type to create: html, appGroup, suggestions (next-app suggestions widget, span-aware), or categories (full-page app-category widget rendering frecency_categories_list).",
      "enum": [
        "html",
        "appGroup",
        "suggestions",
        "categories"
      ],
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "widgetType"
  ],
  "type": "object"
}
```

## frecency_agent_card_manage

Dismiss or snooze one of your own agent cards. Acting on a card (approve/decline) is the owner tap only and cannot be done through this tool.

Ordinary command: `agentCardManage`. [Token scope definitions](token-permissions.md#agentcardmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("agentCardManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["dismiss", "snooze"]} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `cardId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `snoozeMinutes` | No | `integer` | `60` | See the complete schema below. {"maximum": 10080, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "dismiss",
        "snooze"
      ],
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "cardId": {
      "maxLength": 64,
      "type": "string"
    },
    "snoozeMinutes": {
      "default": 60,
      "maximum": 10080,
      "minimum": 1,
      "type": "integer"
    }
  },
  "required": [
    "action",
    "cardId"
  ],
  "type": "object"
}
```

## frecency_agent_card_post

Post a structured proactive agent card to the home surface: kind briefing/alert/approval/status, priority low/normal/high/urgent, plain-text title/body, mandatory expiry, optional dedupeKey (re-posting updates your card; kind/actions and, for approvals, title/body cannot change on update), and at most 4 allowlisted actions (approve, decline, dismiss, snooze, openPage, launchApp, openUrl https, openMuse with museOpen authority). Cards are data, never HTML or arbitrary intents. Approval cards require approve+decline and only record the owner decision on the change feed; card actions require a real owner touch and cannot be tapped by automation. Subject to owner quiet hours, scoped priority cap and per-actor anti-spam rate limits. Explicit command.agentCardPost grant or agentCards.post.

Ordinary command: `agentCardPost`. [Token scope definitions](token-permissions.md#agentcardpost). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("agentCardPost", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `actions` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 4} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `body` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 600} |
| `dedupeKey` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `expiresInMinutes` | No | `integer` | `1440` | See the complete schema below. {"maximum": 10080, "minimum": 1} |
| `kind` | No | `string` | `Not declared` | briefing, alert, approval or status. {"maxLength": 16} |
| `priority` | No | `string` | `Not declared` | low, normal (default), high or urgent. {"maxLength": 8} |
| `title` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 120} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "actions": {
      "items": {
        "additionalProperties": false,
        "properties": {
          "actionId": {
            "maxLength": 32,
            "type": "string"
          },
          "component": {
            "maxLength": 255,
            "type": "string"
          },
          "kind": {
            "maxLength": 16,
            "type": "string"
          },
          "label": {
            "maxLength": 48,
            "type": "string"
          },
          "pageId": {
            "maxLength": 64,
            "type": "string"
          },
          "snoozeMinutes": {
            "maximum": 10080,
            "minimum": 1,
            "type": "integer"
          },
          "url": {
            "maxLength": 512,
            "type": "string"
          }
        },
        "required": [
          "actionId",
          "kind"
        ],
        "type": "object"
      },
      "maxItems": 4,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "body": {
      "maxLength": 600,
      "type": "string"
    },
    "dedupeKey": {
      "maxLength": 64,
      "type": "string"
    },
    "expiresInMinutes": {
      "default": 1440,
      "maximum": 10080,
      "minimum": 1,
      "type": "integer"
    },
    "kind": {
      "description": "briefing, alert, approval or status.",
      "maxLength": 16,
      "type": "string"
    },
    "priority": {
      "description": "low, normal (default), high or urgent.",
      "maxLength": 8,
      "type": "string"
    },
    "title": {
      "maxLength": 120,
      "type": "string"
    }
  },
  "required": [
    "title"
  ],
  "type": "object"
}
```

## frecency_agent_cards_list

List agent cards visible to this actor (scoped actors see only their own; owner sees all), priority-ordered, with state, expiry, visibility under quiet hours and resolution. includeResolved reports recently resolved cards.

Ordinary command: `agentCardsList`. [Token scope definitions](token-permissions.md#agentcardslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("agentCardsList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `includeResolved` | No | `boolean` | `Not declared` | See the complete schema below. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "includeResolved": {
      "type": "boolean"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_agent_cards_policy

Get or set the owner agent-card posting policy: quiet hours (device-local minutes), urgent during quiet hours, maximum active cards, per-actor hourly/daily post caps and the maximum priority scoped actors may post. A corrupt policy fails closed and is reported as policyCorrupt; set repairs it. Set is owner-only in the handler whatever grant is presented; policy is private state outside configuration, backup and sync.

Ordinary command: `agentCardsPolicy`. [Token scope definitions](token-permissions.md#agentcardspolicy). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("agentCardsPolicy", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["get", "set"]} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `maximumActiveCards` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 100, "minimum": 1} |
| `maximumPostsPerDay` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1440, "minimum": 1} |
| `maximumPostsPerHour` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 240, "minimum": 1} |
| `quietEndMinute` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1439, "minimum": 0} |
| `quietHoursEnabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `quietStartMinute` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1439, "minimum": 0} |
| `scopedMaximumPriority` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 8} |
| `urgentDuringQuietHours` | No | `boolean` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "get",
        "set"
      ],
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "maximumActiveCards": {
      "maximum": 100,
      "minimum": 1,
      "type": "integer"
    },
    "maximumPostsPerDay": {
      "maximum": 1440,
      "minimum": 1,
      "type": "integer"
    },
    "maximumPostsPerHour": {
      "maximum": 240,
      "minimum": 1,
      "type": "integer"
    },
    "quietEndMinute": {
      "maximum": 1439,
      "minimum": 0,
      "type": "integer"
    },
    "quietHoursEnabled": {
      "type": "boolean"
    },
    "quietStartMinute": {
      "maximum": 1439,
      "minimum": 0,
      "type": "integer"
    },
    "scopedMaximumPriority": {
      "maxLength": 8,
      "type": "string"
    },
    "urgentDuringQuietHours": {
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_app_action

Run one app action on a launchable component: launch, addShortcut, appInfo, uninstall, or forceStop. Force stop prefers the Shizuku shell bridge when ready, else root, and reports root_unavailable when neither is available. Uninstall asks Android to show its confirmation dialog; outcome uninstall_confirmation_requested means dispatched, not removed — removal is observed and logged separately.

Ordinary command: `appAction`. [Token scope definitions](token-permissions.md#appaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("appAction", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | One of launch, addShortcut, appInfo, uninstall, forceStop. {"enum": ["launch", "addShortcut", "appInfo", "uninstall", "forceStop"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `component` | Yes | `string` | `Not declared` | Flattened Android component from frecency_app_catalogue, such as com.example/com.example.MainActivity. {"maxLength": 512} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "One of launch, addShortcut, appInfo, uninstall, forceStop.",
      "enum": [
        "launch",
        "addShortcut",
        "appInfo",
        "uninstall",
        "forceStop"
      ],
      "maxLength": 32,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "component": {
      "description": "Flattened Android component from frecency_app_catalogue, such as com.example/com.example.MainActivity.",
      "maxLength": 512,
      "type": "string"
    }
  },
  "required": [
    "action",
    "component"
  ],
  "type": "object"
}
```

## frecency_app_archive

Launcher-level app archive (freeze) beyond the hide list, and unused-app detection. action=list: archived apps with archivedAt and Android-archive state. action=archive/unarchive: move one package in/out of the archive; archived apps leave every Frecency surface (drawer/search/dock/groups/catalogue/snapshot/notifications/shortcuts) and frecency ranking. This is NOT an Android freeze: without root/device-owner Frecency cannot stop or disable another app, and the app stays launchable outside Frecency. requestAndroidArchive=true additionally asks Android's archive API (API 35+, installer-of-record only); the result reports requested/failed, never verified. action=unused: surfacing only, candidates not used in unusedDays (default 60) with reasons; nothing is archived automatically, and without usage access only install age is used and reported. Hidden/archived packages are excluded for actors without hidden authority. Explicit command.appArchive grant only; archive/unarchive need the launcher.frecency cell.

Ordinary command: `appArchive`. [Token scope definitions](token-permissions.md#apparchive). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("appArchive", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["list", "archive", "unarchive", "unused"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |
| `packageName` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `requestAndroidArchive` | No | `boolean` | `false` | See the complete schema below. |
| `unusedDays` | No | `integer` | `60` | See the complete schema below. {"maximum": 365, "minimum": 7} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "list",
        "archive",
        "unarchive",
        "unused"
      ],
      "maxLength": 16,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    },
    "packageName": {
      "maxLength": 255,
      "type": "string"
    },
    "requestAndroidArchive": {
      "default": false,
      "type": "boolean"
    },
    "unusedDays": {
      "default": 60,
      "maximum": 365,
      "minimum": 7,
      "type": "integer"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_app_catalogue

List the launcher app catalogue with stable semantic IDs, human labels, package names, and components, plus the supported app actions. Optional query filters on label and package name; with usage authority, query matches rank by text-match quality then frecency. offset/limit page the result (follow nextOffset while hasMore); entryCount is the full match count. sort is label (default), foreground (descending foregroundMilliseconds over windowDays, default 7; falls back to label order with null values when usage access is missing) or frecency (pins first in config order, then model score with frecencyScore per entry, excluded packages removed; needs explicit command.appCatalogue.sort.frecency, command.appCatalogue, or apps.read.v3; non-owner scores are rounded to two decimals). Hidden apps are excluded unless includeHidden is true, which needs frecency/hidden authority (apps.read.v3, launcher.read.v3, launcher.edit.v4, command.frecencyGet, command.appCatalogue or command.configGet); entries then carry hidden flags. Hide is presentation, not access control.

Ordinary command: `appCatalogue`. [Token scope definitions](token-permissions.md#appcatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("appCatalogue", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `includeHidden` | No | `boolean` | `Not declared` | Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"maximum": 512, "minimum": 1} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"maximum": 100000, "minimum": 0} |
| `query` | No | `string` | `Not declared` | Case-insensitive filter matched against the app label and its package name. {"maxLength": 256} |
| `sort` | No | `string` | `Not declared` | Sort order: label (default), foreground (descending foregroundMilliseconds) or frecency (model score; T3 grant required). {"enum": ["label", "foreground", "frecency"], "maxLength": 32} |
| `windowDays` | No | `integer` | `7` | Foreground-usage window in days. Defaults to 7. {"maximum": 90, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "includeHidden": {
      "description": "Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied.",
      "type": "boolean"
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "query": {
      "description": "Case-insensitive filter matched against the app label and its package name.",
      "maxLength": 256,
      "type": "string"
    },
    "sort": {
      "description": "Sort order: label (default), foreground (descending foregroundMilliseconds) or frecency (model score; T3 grant required).",
      "enum": [
        "label",
        "foreground",
        "frecency"
      ],
      "maxLength": 32,
      "type": "string"
    },
    "windowDays": {
      "default": 7,
      "description": "Foreground-usage window in days. Defaults to 7.",
      "maximum": 90,
      "minimum": 1,
      "type": "integer"
    }
  },
  "type": "object"
}
```

## frecency_app_icon

Read launchable activity icons as bounded encoded images. Use component for one icon or components (up to 32) for a batch in one round trip; results keyed by component under icons. sizePixels defaults to 64, accepts 16 through 128, and buckets to 64/96/128. format png (default) or webp (smaller). Works through the shared HTML and network command API.

Ordinary command: `appIcon`. [Token scope definitions](token-permissions.md#appicon). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("appIcon", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `component` | No | `string` | `Not declared` | Exact launchable component from appCatalogue. {"maxLength": 512} |
| `components` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 32, "minItems": 1} |
| `format` | No | `string` | `Not declared` | png or webp. {"maxLength": 8} |
| `sizePixels` | No | `integer` | `64` | See the complete schema below. {"maximum": 128, "minimum": 16} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "component": {
      "description": "Exact launchable component from appCatalogue.",
      "maxLength": 512,
      "type": "string"
    },
    "components": {
      "items": {
        "description": "Exact launchable component from appCatalogue.",
        "maxLength": 512,
        "type": "string"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array"
    },
    "format": {
      "description": "png or webp.",
      "maxLength": 8,
      "type": "string"
    },
    "sizePixels": {
      "default": 64,
      "maximum": 128,
      "minimum": 16,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_app_shortcuts

Launcher shortcut catalogue via LauncherApps. Requires Frecency to be the default launcher (shortcut-host permission); when not held the blocker is reported and no partial data returns. Hidden apps are excluded without hidden authority. Labels are app-supplied text, bounded, never markup. Explicit command.appShortcuts grant or apps.read.v4.

Ordinary command: `appShortcuts`. [Token scope definitions](token-permissions.md#appshortcuts). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("appShortcuts", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |
| `packageName` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `query` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    },
    "packageName": {
      "maxLength": 255,
      "type": "string"
    },
    "query": {
      "maxLength": 128,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_appearance_get

Read appearance by scope: widgetDefault (default widget style), background (launcher background), themeFile (one theme document by themeId; explicit command.appearanceGet grant only, never bundle authority). launcher.read.v5 for the first two scopes.

Ordinary command: `appearanceGet`. [Token scope definitions](token-permissions.md#appearanceget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("appearanceGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `scope` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["widgetDefault", "background", "themeFile"], "maxLength": 64} |
| `themeId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "scope": {
      "enum": [
        "widgetDefault",
        "background",
        "themeFile"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "themeId": {
      "maxLength": 128,
      "type": "string"
    }
  },
  "required": [
    "scope"
  ],
  "type": "object"
}
```

## frecency_appearance_set

Write appearance by scope: widgetDefault or background (launcher.edit.v6). document is the style/background object; clear=true resets background to none or the widget default style to factory. scope=themeFile is refused: theme-file write has no undo pre-image this tranche. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `appearanceSet`. [Token scope definitions](token-permissions.md#appearanceset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("appearanceSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `clear` | No | `boolean` | `Not declared` | See the complete schema below. |
| `document` | No | `object` | `Not declared` | Style or background document. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `scope` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["widgetDefault", "background", "themeFile"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "clear": {
      "type": "boolean"
    },
    "document": {
      "description": "Style or background document.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "maxLength": 128,
      "type": "string"
    },
    "scope": {
      "enum": [
        "widgetDefault",
        "background",
        "themeFile"
      ],
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [
    "scope"
  ],
  "type": "object"
}
```

## frecency_automation_dispatch

Run the typed action array used by HTML widgets. Action fields: frecency://docs/guides/actions-state; Accessibility actions and humanized gestures: frecency://docs/guides/actions-ui.

Ordinary command: `automationDispatch`. [Token scope definitions](token-permissions.md#automationdispatch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("automationDispatch", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `actions` | Yes | `array` | `Not declared` | Non-empty typed action array for HTML widgets. |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `sourceWidgetAddress` | Yes | `string` | `Not declared` | Stable source HTML widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "actions": {
      "description": "Non-empty typed action array for HTML widgets.",
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "sourceWidgetAddress": {
      "description": "Stable source HTML widget address in 1H2V-widget-id form.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "sourceWidgetAddress",
    "actions"
  ],
  "type": "object"
}
```

## frecency_automation_history

Browse persistent causal automation metadata with seven-day/20000-record retention. Exact optional kind/name/outcome/traceId/recordId filters; newest first, limit/offset pagination. Links event to handler and command via traceId and parentId. No request arguments or payloads. Payload retention is separate. History starts at installation; it is not an audit of every Android action. Script simulation was removed with the script runtime in 0.97.0.

Ordinary command: `automationHistory`. [Token scope definitions](token-permissions.md#automationhistory). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("automationHistory", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `kind` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `name` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |
| `outcome` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `recordId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `traceId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "kind": {
      "maxLength": 160,
      "type": "string"
    },
    "limit": {
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "name": {
      "maxLength": 160,
      "type": "string"
    },
    "offset": {
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    },
    "outcome": {
      "maxLength": 160,
      "type": "string"
    },
    "recordId": {
      "maxLength": 36,
      "type": "string"
    },
    "traceId": {
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_automation_history_event

Read a retained event payload by automationHistory event recordId. This grant discloses all event sources; current Android source permissions are rechecked. Expired, omitted or restarted journal payloads fail explicitly.

Ordinary command: `automationHistoryEvent`. [Token scope definitions](token-permissions.md#automationhistoryevent). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("automationHistoryEvent", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `recordId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "recordId": {
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "recordId"
  ],
  "type": "object"
}
```

## frecency_automation_service_sync

Ask the private Android service to reload its public configuration and re-register widget event subscriptions.

Ordinary command: `automationServiceSync`. [Token scope definitions](token-permissions.md#automationservicesync). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("automationServiceSync", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_automation_status

Read automation event types, widget subscription fields, Android access state and inactive widget units.

Ordinary command: `automationStatus`. [Token scope definitions](token-permissions.md#automationstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("automationStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_backup_create

Create an AES-GCM encrypted portable home and widget-state snapshot. Passphrase required. Remote credentials and control ports always remain outside backups. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `backupCreate`. [Token scope definitions](token-permissions.md#backupcreate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("backupCreate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `passphrase` | Yes | `string` | `Not declared` | Backup encryption passphrase. Never log or put it in prompts. {"maxLength": 1024, "minLength": 12} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "passphrase": {
      "description": "Backup encryption passphrase. Never log or put it in prompts.",
      "maxLength": 1024,
      "minLength": 12,
      "type": "string"
    }
  },
  "required": [
    "passphrase"
  ],
  "type": "object"
}
```

## frecency_backup_preview

Decrypt and validate an archive into protected staging without replacing current state. Returns counts, previewId and sha256 for explicit restore confirmation. Preview expires after 15 minutes. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `backupPreview`. [Token scope definitions](token-permissions.md#backuppreview). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("backupPreview", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `passphrase` | Yes | `string` | `Not declared` | Backup encryption passphrase. Never log or put it in prompts. {"maxLength": 1024, "minLength": 12} |
| `path` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 4096} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "passphrase": {
      "description": "Backup encryption passphrase. Never log or put it in prompts.",
      "maxLength": 1024,
      "minLength": 12,
      "type": "string"
    },
    "path": {
      "maxLength": 4096,
      "type": "string"
    }
  },
  "required": [
    "path",
    "passphrase"
  ],
  "type": "object"
}
```

## frecency_backup_restore

Replace home from a validated preview, with rollback recovery and an undo-journal entry for the previous configuration document (partial scope: assets and custom-app runtime are not in the undo pre-image; owner allowWithoutUndo proceeds when the pre-image exceeds the journal cap). A legacy chat section in an older archive is ignored. Requires previewId, exact sha256 and confirm=true. Restored widgets remain inactive unless activateAutomation=true. Imported pending or claimed app timers always require review; active alerts and native sessions are not resumed. Remote auth and ports remain.

Ordinary command: `backupRestore`. [Token scope definitions](token-permissions.md#backuprestore). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("backupRestore", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `activateAutomation` | No | `boolean` | `false` | See the complete schema below. |
| `allowWithoutUndo` | No | `boolean` | `false` | See the complete schema below. |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `confirm` | Yes | `boolean` | `false` | See the complete schema below. |
| `previewId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `sha256` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "activateAutomation": {
      "default": false,
      "type": "boolean"
    },
    "allowWithoutUndo": {
      "default": false,
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "confirm": {
      "default": false,
      "type": "boolean"
    },
    "previewId": {
      "maxLength": 36,
      "type": "string"
    },
    "sha256": {
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [
    "previewId",
    "sha256",
    "confirm"
  ],
  "type": "object"
}
```

## frecency_backups_list

List encrypted archive paths and metadata without reading contents. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `backupsList`. [Token scope definitions](token-permissions.md#backupslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("backupsList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_bridges_get

Read bridge enablement, allowlists, destinations and dormant-holder suspension. Owner-only and non-delegable: explicit command.bridgesGet grants are inert. Tasker is a general bridge: its section is the gate plus last-run outcome and any pre-0.98 migration notice (previously allowlisted task names; inbound removed). Works in safe mode.

Ordinary command: `bridgesGet`. [Token scope definitions](token-permissions.md#bridgesget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("bridgesGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_bridges_update

Update bridge allowlists/destinations (owner only, sensitive admin). Enabling or disabling a bridge, dormant-holder reaffirmation and corrupt-state reset are phone-only enrolment acts and are refused for owner tokens and jobs. patch fields: termux{enabled,allowedRoots}, tasker{enabled,writeEnabled,writePrefix} (writeEnabled/writePrefix are phone-only like enablement), muse{enabled,deepLinkTemplate}, share{enabled,destinations,autoForwardTextDestinationId}, reaffirmHolders (bridge:holder ids), reset. Optional expectedRevision CAS from bridgesGet. Enabling bumps the dormant-grant epoch: pre-existing scoped holders are suspended until reaffirmed on the phone.

Ordinary command: `bridgesUpdate`. [Token scope definitions](token-permissions.md#bridgesupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("bridgesUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `fieldClass` | No | `string` | `Not declared` | Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only. {"maxLength": 16} |
| `patch` | Yes | `object` | `Not declared` | Bridge patch document; unknown fields are rejected. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedRevision": {
      "maxLength": 128,
      "type": "string"
    },
    "fieldClass": {
      "description": "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only.",
      "maxLength": 16,
      "type": "string"
    },
    "patch": {
      "description": "Bridge patch document; unknown fields are rejected.",
      "type": "object"
    }
  },
  "required": [
    "patch"
  ],
  "type": "object"
}
```

## frecency_capabilities

Discover what this build can do, what is blocked and by what, and what the caller may use: build identity, caller grants, feature registry with state/blockedBy/tools, and (owner only) transports, device access, bridges, limits and audit chain head. Scoped callers receive a fail-closed allowlisted view: only their own caller block, features whose tools they can call, and blockers for those features. Explicit command.capabilities grant only; not a base tool.

Ordinary command: `capabilities`. [Token scope definitions](token-permissions.md#capabilities). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("capabilities", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_categories_list

List app categories (first-class named membership lists, independent of placed widgets): id, title, member components and counts, whether categories are materialized (absent namespace means implicit categories derived from enabled app-group widgets, id = group widget id; the first categoryManage write materializes them), plus ungrouped launchable apps (label, component, packageName; hidden apps excluded without hidden authority) up to limit. An app may belong to several categories. The native categories widget and the Frequent widget category sections render from this list. Needs explicit command.categoriesList, launcher.read.v6 or launcher.edit.v7.

Ordinary command: `categoriesList`. [Token scope definitions](token-permissions.md#categorieslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("categoriesList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `Not declared` | Maximum ungrouped apps to return, 1 to 512. Defaults to 512. {"maximum": 512, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "description": "Maximum ungrouped apps to return, 1 to 512. Defaults to 512.",
      "maximum": 512,
      "minimum": 1,
      "type": "integer"
    }
  },
  "type": "object"
}
```

## frecency_category_manage

Create, rename, delete and assign apps to categories. action create: title, optional categoryId (slug derived from title when omitted) and optional initial components. rename: categoryId and title. delete: categoryId and confirm true; members become ungrouped, placed app-group tiles are untouched. assign/unassign: categoryId plus component or components (idempotent; an app may be in several categories). Membership is per package. The first write materializes implicit app-group-derived categories. Optional expectedConfigRevision CAS. Journaled for undo. Returns the full category list with ungrouped apps. Blocked in safe mode. Needs explicit command.categoryManage or launcher.edit.v7.

Ordinary command: `categoryManage`. [Token scope definitions](token-permissions.md#categorymanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("categoryManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | One of create, rename, delete, assign, or unassign. {"enum": ["create", "rename", "delete", "assign", "unassign"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `categoryId` | No | `string` | `Not declared` | Category id from frecency_categories_list. Required except create, where it optionally names the new category. {"maxLength": 80} |
| `component` | No | `string` | `Not declared` | Flattened Android component from frecency_app_catalogue, such as com.example/com.example.MainActivity. {"maxLength": 512} |
| `components` | No | `array` | `Not declared` | Components for create (initial members) or assign/unassign, from frecency_app_catalogue. {"maxItems": 128, "minItems": 1} |
| `confirm` | No | `boolean` | `Not declared` | Must be true for destructive actions (page/widget delete, replacing a library package). |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS; mismatch fails with config_revision_conflict. {"maxLength": 80} |
| `title` | No | `string` | `Not declared` | Category title for create/rename, at most 120 characters. {"maxLength": 120} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "One of create, rename, delete, assign, or unassign.",
      "enum": [
        "create",
        "rename",
        "delete",
        "assign",
        "unassign"
      ],
      "maxLength": 32,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "categoryId": {
      "description": "Category id from frecency_categories_list. Required except create, where it optionally names the new category.",
      "maxLength": 80,
      "type": "string"
    },
    "component": {
      "description": "Flattened Android component from frecency_app_catalogue, such as com.example/com.example.MainActivity.",
      "maxLength": 512,
      "type": "string"
    },
    "components": {
      "description": "Components for create (initial members) or assign/unassign, from frecency_app_catalogue.",
      "items": {
        "maxLength": 512,
        "type": "string"
      },
      "maxItems": 128,
      "minItems": 1,
      "type": "array"
    },
    "confirm": {
      "description": "Must be true for destructive actions (page/widget delete, replacing a library package).",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS; mismatch fails with config_revision_conflict.",
      "maxLength": 80,
      "type": "string"
    },
    "title": {
      "description": "Category title for create/rename, at most 120 characters.",
      "maxLength": 120,
      "type": "string"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_category_suggest

Suggest a category for each ungrouped launchable app (hidden apps excluded without hidden authority) with a local heuristic over label, package segments, existing category titles and member profiles, plus a curated keyword lexicon for common categories (Finance, Security, Travel, Shopping, Food, Health, Media, Games, Productivity, Social, System, AI, Dev, Home, Auto, Kids, Photos). No network and no usage data. Each suggestion carries component, label, packageName, categoryId/categoryTitle when an existing category fits, suggestedNewCategory when only a canonical new category fits, score, confidence (high/medium/low/none) and reasons. Suggestions are advisory: apply them with frecency_category_manage assign (creating the category first when suggestedNewCategory is set). Needs explicit command.categorySuggest, launcher.read.v6 or launcher.edit.v7.

Ordinary command: `categorySuggest`. [Token scope definitions](token-permissions.md#categorysuggest). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("categorySuggest", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `Not declared` | Maximum suggestions to return, 1 to 512. Defaults to 512. {"maximum": 512, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "description": "Maximum suggestions to return, 1 to 512. Defaults to 512.",
      "maximum": 512,
      "minimum": 1,
      "type": "integer"
    }
  },
  "type": "object"
}
```

## frecency_chrome_get

Read the native chrome configuration: dockMode (static, recents, frecency or predictive), dockCount, dockHeightDp, dockShowLabels, rememberLastPage, groupAutoSort, pageIndicatorMode (auto, compact, overlay, autoHide or hidden), the ordered chromeShortcuts mini-shortcut row, and usageAccessAvailable for the recents/frecency/predictive dock. Returns configuration only, never the dock app list or usage data.

Ordinary command: `chromeGet`. [Token scope definitions](token-permissions.md#chromeget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("chromeGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_chrome_set

Partially update the native chrome configuration; at least one field is required and omitted fields keep their values. dockMode static hides the native dock row (page dock widgets only), recents shows most recently foregrounded apps, frecency ranks by frequency plus recency, predictive puts next-app suggestions first and fills remaining slots from the frecency ranking (computed even with no suggestions widget placed; hidden/excluded/dont-learn never appear); the dynamic modes need Android usage access for their ranking and exclude Frecency itself. dockCount is 1 to 16 (the row scrolls horizontally past the screen width). dockHeightDp is the dock row height, 48 to 96, default 64; icons match the frequent-apps grid (48dp at the default height) with no pill background. dockShowLabels shows text labels under bottom chrome shortcut icons only (default false; toggle tiles always label; the frequent/recents dock row never labels). rememberLastPage (default true) returns Home to the last selected page instead of the home page, across app launches and process death. groupAutoSort (default true) is the global default for in-group member order: pins first, then frecency plus next-app prediction, hysteresis-stable; a group widget autoSort field overrides it per group. pageIndicatorMode auto is the full rail, compact shrinks it in layout, overlay floats it over the page, autoHide (default) floats it over the page taking no layout space and fades it after page changes, hidden removes it. Both axes use the same mode; a rail appears only when its axis has at least two pages. chromeShortcuts replaces the whole bottom mini-shortcut row (0 to 8 entries; empty hides the row unless page indicators are also hidden, in which case one launcher-control pill stays as a touch path to settings): each entry is {kind:app, component, label?} with a component from frecency_app_catalogue, {kind:action, action:appDrawer|pageSearch|assistant|launcherControl, label?}, {kind:toggle, toggle:mcp|tsnet|accessibilityGate|notificationGate|doNotDisturb|flashlight|safeMode|shizuku|termux|tasker, label?} quick-toggle tile with live state, or {kind:page, pageId, label?}. Saved under launcher.chrome; builds before 0.40.0 preserve but ignore it. Blocked in safe mode.

Ordinary command: `chromeSet`. [Token scope definitions](token-permissions.md#chromeset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("chromeSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `chromeShortcuts` | No | `array` | `Not declared` | Ordered mini-shortcuts replacing the bottom chrome row. Each item is an object: {kind:app, component, label?}, {kind:action, action, label?}, {kind:toggle, toggle, label?} or {kind:page, pageId, label?}. {"maxItems": 8, "minItems": 0} |
| `dockCount` | No | `integer` | `Not declared` | Dock entries to show, 1 to 16. {"maximum": 16, "minimum": 1} |
| `dockHeightDp` | No | `integer` | `Not declared` | Dock row height in dp, 48 to 96, default 64. {"maximum": 96, "minimum": 48} |
| `dockMode` | No | `string` | `Not declared` | Dock row mode: static, recents, frecency or predictive. {"maxLength": 32} |
| `dockShowLabels` | No | `boolean` | `Not declared` | Show text labels under dock icons. |
| `groupAutoSort` | No | `boolean` | `Not declared` | Global default: auto-sort group members by frecency and prediction (default true). |
| `pageIndicatorMode` | No | `string` | `Not declared` | Page indicator mode: auto, compact, overlay, autoHide or hidden. {"maxLength": 32} |
| `rememberLastPage` | No | `boolean` | `Not declared` | Return Home to the last selected page (default true). |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "chromeShortcuts": {
      "description": "Ordered mini-shortcuts replacing the bottom chrome row. Each item is an object: {kind:app, component, label?}, {kind:action, action, label?}, {kind:toggle, toggle, label?} or {kind:page, pageId, label?}.",
      "items": {
        "additionalProperties": false,
        "properties": {
          "action": {
            "description": "Built-in action for kind action: appDrawer, pageSearch, assistant or launcherControl.",
            "type": "string"
          },
          "component": {
            "description": "Launchable component for kind app, from frecency_app_catalogue.",
            "type": "string"
          },
          "kind": {
            "description": "app, action, toggle or page.",
            "type": "string"
          },
          "label": {
            "description": "Optional accessible label override.",
            "type": "string"
          },
          "pageId": {
            "description": "Launcher page ID for kind page.",
            "type": "string"
          },
          "toggle": {
            "description": "Quick toggle for kind toggle: mcp, tsnet, accessibilityGate, notificationGate, doNotDisturb, flashlight, safeMode, shizuku, termux or tasker.",
            "type": "string"
          }
        },
        "required": [
          "kind"
        ],
        "type": "object"
      },
      "maxItems": 8,
      "minItems": 0,
      "type": "array"
    },
    "dockCount": {
      "description": "Dock entries to show, 1 to 16.",
      "maximum": 16,
      "minimum": 1,
      "type": "integer"
    },
    "dockHeightDp": {
      "description": "Dock row height in dp, 48 to 96, default 64.",
      "maximum": 96,
      "minimum": 48,
      "type": "integer"
    },
    "dockMode": {
      "description": "Dock row mode: static, recents, frecency or predictive.",
      "maxLength": 32,
      "type": "string"
    },
    "dockShowLabels": {
      "description": "Show text labels under dock icons.",
      "type": "boolean"
    },
    "groupAutoSort": {
      "description": "Global default: auto-sort group members by frecency and prediction (default true).",
      "type": "boolean"
    },
    "pageIndicatorMode": {
      "description": "Page indicator mode: auto, compact, overlay, autoHide or hidden.",
      "maxLength": 32,
      "type": "string"
    },
    "rememberLastPage": {
      "description": "Return Home to the last selected page (default true).",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_config_diff

Diff configuration documents by stable ID (pages/widgets matched by ID, so moves read as moves). from defaults to current; fromRevision resolves a retained undo pre-image; to defaults to current. fromRevision resolves only pre-images visible to the caller (own entries, or any for the owner); another actor's pre-image reads as not-found. An invalid to document returns valid=false with the validation error instead of throwing. HTML sources diff as hash+line counts unless includeSource and the caller is owner or holds configGet. Explicit command.configDiff grant only; never part of launcher.read.

Ordinary command: `configDiff`. [Token scope definitions](token-permissions.md#configdiff). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("configDiff", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `from` | No | `object` | `Not declared` | See the complete schema below. |
| `fromRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `includeSource` | No | `boolean` | `false` | See the complete schema below. |
| `to` | No | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "from": {
      "type": "object"
    },
    "fromRevision": {
      "maxLength": 80,
      "type": "string"
    },
    "includeSource": {
      "default": false,
      "type": "boolean"
    },
    "to": {
      "type": "object"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_config_get

Read the complete validated Frecency configuration document with its structural configRevision and configFullRevision.

Ordinary command: `configGet`. [Token scope definitions](token-permissions.md#configget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("configGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_config_replace

Validate, journal, atomically save, and reload a complete Frecency configuration document. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision is a CAS guard against concurrent edits; allowWithoutUndo (owner only) proceeds when the undo pre-image exceeds the journal cap.

Ordinary command: `configReplace`. [Token scope definitions](token-permissions.md#configreplace). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("configReplace", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `allowWithoutUndo` | No | `boolean` | `Not declared` | Owner only: proceed even when the undo pre-image exceeds the journal cap. |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `config` | Yes | `object` | `Not declared` | Complete Frecency configuration document. |
| `expectedCurrentRevision` | No | `string` | `Not declared` | Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "allowWithoutUndo": {
      "description": "Owner only: proceed even when the undo pre-image exceeds the journal cap.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "config": {
      "description": "Complete Frecency configuration document.",
      "type": "object"
    },
    "expectedCurrentRevision": {
      "description": "Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict.",
      "maxLength": 80,
      "type": "string"
    }
  },
  "required": [
    "config"
  ],
  "type": "object"
}
```

## frecency_config_reset

Restore the bundled Frecency configuration while retaining permitted unknown root namespaces. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace.

Ordinary command: `reset`. [Token scope definitions](token-permissions.md#reset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("reset", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `allowWithoutUndo` | No | `boolean` | `Not declared` | Owner only: proceed even when the undo pre-image exceeds the journal cap. |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedCurrentRevision` | No | `string` | `Not declared` | Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "allowWithoutUndo": {
      "description": "Owner only: proceed even when the undo pre-image exceeds the journal cap.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedCurrentRevision": {
      "description": "Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict.",
      "maxLength": 80,
      "type": "string"
    }
  },
  "type": "object"
}
```

## frecency_config_seed

Validate, journal, atomically save, and reload a complete Frecency configuration document before launcher use. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace.

Ordinary command: `configSeed`. [Token scope definitions](token-permissions.md#configseed). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("configSeed", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `allowWithoutUndo` | No | `boolean` | `Not declared` | Owner only: proceed even when the undo pre-image exceeds the journal cap. |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `config` | Yes | `object` | `Not declared` | Complete Frecency configuration document. |
| `expectedCurrentRevision` | No | `string` | `Not declared` | Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "allowWithoutUndo": {
      "description": "Owner only: proceed even when the undo pre-image exceeds the journal cap.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "config": {
      "description": "Complete Frecency configuration document.",
      "type": "object"
    },
    "expectedCurrentRevision": {
      "description": "Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict.",
      "maxLength": 80,
      "type": "string"
    }
  },
  "required": [
    "config"
  ],
  "type": "object"
}
```

## frecency_config_validate

Dry-run the strict configuration parse and validation used by configReplace, without saving, rendering or activating anything. Returns valid with page/widget counts, or a configuration_invalid error. Works in safe mode and while storage access blocks the saved configuration.

Ordinary command: `configValidate`. [Token scope definitions](token-permissions.md#configvalidate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("configValidate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `config` | Yes | `object` | `Not declared` | Complete Frecency configuration document. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "config": {
      "description": "Complete Frecency configuration document.",
      "type": "object"
    }
  },
  "required": [
    "config"
  ],
  "type": "object"
}
```

## frecency_content_batch

Apply at most 32 validated writes atomically within one Android provider. Earlier create results may supply allowlisted foreign-key back references. No arbitrary URI or SQL.

Ordinary command: `contentBatch`. [Token scope definitions](token-permissions.md#contentbatch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("contentBatch", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `operations` | Yes | `array` | `Not declared` | See the complete schema below. {"maxItems": 32, "minItems": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "operations": {
      "items": {
        "additionalProperties": false,
        "properties": {
          "backReferences": {
            "description": "Batch-only foreign-key column to earlier create-operation index, within the same provider.",
            "type": "object"
          },
          "id": {
            "maximum": 2147483647,
            "minimum": 1,
            "type": "integer"
          },
          "operation": {
            "description": "create, update or delete. Updates and deletes require one positive row id.",
            "enum": [
              "create",
              "update",
              "delete"
            ],
            "maxLength": 16,
            "type": "string"
          },
          "resource": {
            "description": "Resource from nativeDataStatus.resources.",
            "enum": [
              "rawContacts",
              "contactData",
              "calendarEvents",
              "calendarReminders"
            ],
            "maxLength": 64,
            "type": "string"
          },
          "values": {
            "description": "Allowlisted provider columns and primitive values. Unspecified columns remain unchanged.",
            "type": "object"
          }
        },
        "required": [
          "resource",
          "operation"
        ],
        "type": "object"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array"
    }
  },
  "required": [
    "operations"
  ],
  "type": "object"
}
```

## frecency_content_query

Read one bounded page from an allowlisted Android provider. Filter values use bound arguments. Query is literal substring search. Follow hasMore using offset plus returned item count.

Ordinary command: `contentQuery`. [Token scope definitions](token-permissions.md#contentquery). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("contentQuery", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `columns` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 32, "minItems": 1} |
| `filter` | No | `object` | `Not declared` | Exact equality filters on allowlisted columns. Null matches SQL NULL. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |
| `query` | No | `string` | `Not declared` | Literal substring matched against the resource search columns. {"maxLength": 256} |
| `resource` | Yes | `string` | `Not declared` | Resource from nativeDataStatus.resources. {"enum": ["contacts", "phones", "emails", "rawContacts", "contactData", "calendars", "calendarEvents", "calendarInstances", "calendarReminders"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "columns": {
      "items": {
        "description": "Allowlisted column.",
        "maxLength": 64,
        "type": "string"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array"
    },
    "filter": {
      "description": "Exact equality filters on allowlisted columns. Null matches SQL NULL.",
      "type": "object"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    },
    "query": {
      "description": "Literal substring matched against the resource search columns.",
      "maxLength": 256,
      "type": "string"
    },
    "resource": {
      "description": "Resource from nativeDataStatus.resources.",
      "enum": [
        "contacts",
        "phones",
        "emails",
        "rawContacts",
        "contactData",
        "calendars",
        "calendarEvents",
        "calendarInstances",
        "calendarReminders"
      ],
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [
    "resource"
  ],
  "type": "object"
}
```

## frecency_content_write

Create, update or delete a single Android provider row. Native data status lists writable resources and columns. Android permissions and provider rules apply.

Ordinary command: `contentWrite`. [Token scope definitions](token-permissions.md#contentwrite). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("contentWrite", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `id` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 2147483647, "minimum": 1} |
| `operation` | Yes | `string` | `Not declared` | create, update or delete. Updates and deletes require one positive row id. {"enum": ["create", "update", "delete"], "maxLength": 16} |
| `resource` | Yes | `string` | `Not declared` | Resource from nativeDataStatus.resources. {"enum": ["rawContacts", "contactData", "calendarEvents", "calendarReminders"], "maxLength": 64} |
| `values` | No | `object` | `Not declared` | Allowlisted provider columns and primitive values. Unspecified columns remain unchanged. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "id": {
      "maximum": 2147483647,
      "minimum": 1,
      "type": "integer"
    },
    "operation": {
      "description": "create, update or delete. Updates and deletes require one positive row id.",
      "enum": [
        "create",
        "update",
        "delete"
      ],
      "maxLength": 16,
      "type": "string"
    },
    "resource": {
      "description": "Resource from nativeDataStatus.resources.",
      "enum": [
        "rawContacts",
        "contactData",
        "calendarEvents",
        "calendarReminders"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "values": {
      "description": "Allowlisted provider columns and primitive values. Unspecified columns remain unchanged.",
      "type": "object"
    }
  },
  "required": [
    "resource",
    "operation"
  ],
  "type": "object"
}
```

## frecency_control_ports_get

Read configured control listener ports, listen address, keepalive and record validity. Non-sensitive: launcher.read.v5. Never returns a file path. Works in safe mode.

Ordinary command: `controlPortsGet`. [Token scope definitions](token-permissions.md#controlportsget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("controlPortsGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_control_ports_set

Set control listener ports (1024..65535, distinct). Sensitive and owner-only. There is deliberately no listen-address field: the address is phone-only and is preserved, as is keepalive. Listeners restart and existing connections close; reconnect on the new ports.

Ordinary command: `controlPortsSet`. [Token scope definitions](token-permissions.md#controlportsset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("controlPortsSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `mcpPort` | Yes | `integer` | `Not declared` | See the complete schema below. {"maximum": 65535, "minimum": 1024} |
| `websocketPort` | Yes | `integer` | `Not declared` | See the complete schema below. {"maximum": 65535, "minimum": 1024} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "mcpPort": {
      "maximum": 65535,
      "minimum": 1024,
      "type": "integer"
    },
    "websocketPort": {
      "maximum": 65535,
      "minimum": 1024,
      "type": "integer"
    }
  },
  "required": [
    "websocketPort",
    "mcpPort"
  ],
  "type": "object"
}
```

## frecency_control_status

Read the complete local command contract, limits, transports, and safe-mode state.

Ordinary command: `controlStatus`. [Token scope definitions](token-permissions.md#controlstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("controlStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_crash_logs

List crash logs, or read one by name (crash-<epochMillis>-<pid>.log) with head-kept redacted text. No path argument is accepted. diagnostics.read.

Ordinary command: `crashLogs`. [Token scope definitions](token-permissions.md#crashlogs). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("crashLogs", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `maxBytes` | No | `integer` | `32768` | See the complete schema below. {"maximum": 65536, "minimum": 4096} |
| `name` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "maxBytes": {
      "default": 32768,
      "maximum": 65536,
      "minimum": 4096,
      "type": "integer"
    },
    "name": {
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_data_projection

Read one narrow data projection: agenda (calendar instances in the next hours, title/begin/end/allDay/location only), contacts (display name, starred, hasPhone only; never numbers or emails), frecency (whole launchable pool ranked by frecency: label, component, package, app category or null, predictive-dock flag; hidden apps excluded, no counts or scores), notifications (the policy-filtered important projection, no action tokens), device (battery/charging/storage/network), clock (time, timezone, next alarm), muse (bridge/app state, pending Muse notification count or null when unknown, Frecency approvals pending; counts and booleans only, never notification content) or weather (current/today/hourly/daily for a manually chosen city via Open-Meteo; no location permission, city and units are request parameters). Agenda/contacts need the Android read permission plus phone enrolment and degrade to state=unavailable with a reason. Placed widgets need a per-widget consent for this exact kind and source; other actors need the explicit command.dataProjection.kind.<kind> grant. No bundle includes projections.

Ordinary command: `dataProjection`. [Token scope definitions](token-permissions.md#dataprojection). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("dataProjection", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `city` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `hours` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 168, "minimum": 1} |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["agenda", "contacts", "frecency", "notifications", "device", "clock", "weather", "muse"], "maxLength": 64} |
| `limit` | No | `integer` | `Not declared` | Item cap. kind=frecency may request up to 512 (the whole launchable pool); every other kind is clamped to 50. {"maximum": 512, "minimum": 1} |
| `units` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["fahrenheit", "celsius"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "city": {
      "maxLength": 80,
      "type": "string"
    },
    "hours": {
      "maximum": 168,
      "minimum": 1,
      "type": "integer"
    },
    "kind": {
      "enum": [
        "agenda",
        "contacts",
        "frecency",
        "notifications",
        "device",
        "clock",
        "weather",
        "muse"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "limit": {
      "description": "Item cap. kind=frecency may request up to 512 (the whole launchable pool); every other kind is clamped to 50.",
      "maximum": 512,
      "minimum": 1,
      "type": "integer"
    },
    "units": {
      "enum": [
        "fahrenheit",
        "celsius"
      ],
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [
    "kind"
  ],
  "type": "object"
}
```

## frecency_data_surface_get

Read data-surface state: per-domain content enrolments (calendar/contacts, read and write, with Android permission declared/granted state), per-widget projection consents, file-index configuration and index summary. Owner-only and non-delegable: explicit command.dataSurfaceGet grants are inert. Works in safe mode.

Ordinary command: `dataSurfaceGet`. [Token scope definitions](token-permissions.md#datasurfaceget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("dataSurfaceGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_data_surface_update

Update data-surface state. Owner-only. Enrolments, widget consents, file-index enablement/roots and reset are phone-only (owner UI) and refused for owner tokens; file-index maximumFiles/extensions may be owner-token authored. patch fields: reset, enrolments[{domain,read,write}], widgetConsents[{widgetAddress,kind,enabled}] (the source hash is captured on the phone from the current widget, never supplied), fileIndex{enabled,roots,maximumFiles,extensions}. Optional expectedRevision CAS from dataSurfaceGet. Disabling the file index destroys the stored index.

Ordinary command: `dataSurfaceUpdate`. [Token scope definitions](token-permissions.md#datasurfaceupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("dataSurfaceUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `fieldClass` | No | `string` | `Not declared` | Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only. {"maxLength": 16} |
| `patch` | Yes | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedRevision": {
      "maxLength": 80,
      "type": "string"
    },
    "fieldClass": {
      "description": "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only.",
      "maxLength": 16,
      "type": "string"
    },
    "patch": {
      "type": "object"
    }
  },
  "required": [
    "patch"
  ],
  "type": "object"
}
```

## frecency_device_info

Read the running package, version, process and launcher instance, plus Android device information.

Ordinary command: `deviceInfo`. [Token scope definitions](token-permissions.md#deviceinfo). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("deviceInfo", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_device_state

Read screen, battery, charging, audio, network, RAM, storage and CPU samples. System CPU may be unavailable under Android restrictions.

Ordinary command: `deviceState`. [Token scope definitions](token-permissions.md#devicestate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("deviceState", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_diagnostics

Read local control-plane diagnostics.

Ordinary command: `diagnostics`. [Token scope definitions](token-permissions.md#diagnostics). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("diagnostics", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_diagnostics_bundle

One redacted diagnostics bundle (256 KiB hard cap): status, listener and tsnet projections, launcher log tail, newest crash log. Components the caller may not read are omitted explicitly, never silently included. Never contains the config document, tokens, screenshots, file contents, absolute paths or the tsnet auth URL. diagnostics.read; not safe-mode allowed.

Ordinary command: `diagnosticsBundle`. [Token scope definitions](token-permissions.md#diagnosticsbundle). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("diagnosticsBundle", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `includeCrash` | No | `boolean` | `true` | See the complete schema below. |
| `includeLogs` | No | `boolean` | `true` | See the complete schema below. |
| `includeTsnetLogs` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "includeCrash": {
      "default": true,
      "type": "boolean"
    },
    "includeLogs": {
      "default": true,
      "type": "boolean"
    },
    "includeTsnetLogs": {
      "default": false,
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_display_screenshot

Capture the visible Android display, including other apps, through owner-enabled Accessibility on Android 11+. Secure windows and system rate limits still apply.

Ordinary command: `displayScreenshot`. [Token scope definitions](token-permissions.md#displayscreenshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("displayScreenshot", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_dnd_get

Read the Do Not Disturb interruption filter (all, priority, none, alarms), whether notification-policy access is granted, whether DND can be set, and the Settings recovery action when access is ungranted. ACCESS_NOTIFICATION_POLICY is special access: owner-granted and revocable in Android Settings, default ungranted, and it grants no notification content access. Needs explicit command.dndGet or device.read.v2.

Ordinary command: `dndGet`. [Token scope definitions](token-permissions.md#dndget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("dndGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_dnd_set

Set the Do Not Disturb interruption filter (all, priority, none, alarms). Requires owner-granted notification-policy access; without it the result is permission_required with the Settings recovery action and nothing changes. Outcomes: applied (verified by re-read), requested, permission_required, unavailable. Explicit command.dndSet grant only; no bundle includes it. Blocked in safe mode.

Ordinary command: `dndSet`. [Token scope definitions](token-permissions.md#dndset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("dndSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `filter` | Yes | `string` | `Not declared` | Interruption filter: all, priority, none or alarms. {"maxLength": 32} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "filter": {
      "description": "Interruption filter: all, priority, none or alarms.",
      "maxLength": 32,
      "type": "string"
    }
  },
  "required": [
    "filter"
  ],
  "type": "object"
}
```

## frecency_event_consumer_ack

Persist your actor-namespaced named consumer cursor after successful handling. Cursor must not move backwards or beyond the last dispatched event. Does not run actions. Requires the matching explicit operation grant, events.read.v2, for scoped clients.

Ordinary command: `eventConsumerAck`. [Token scope definitions](token-permissions.md#eventconsumerack). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("eventConsumerAck", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `cursor` | Yes | `integer` | `Not declared` | See the complete schema below. {"maximum": 9007199254740991, "minimum": 0} |
| `name` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "cursor": {
      "maximum": 9007199254740991,
      "minimum": 0,
      "type": "integer"
    },
    "name": {
      "maxLength": 80,
      "type": "string"
    }
  },
  "required": [
    "name",
    "cursor"
  ],
  "type": "object"
}
```

## frecency_event_consumer_forget

Delete one of your actor-namespaced consumers' acknowledgements. A subsequent read starts at zero and may report an expired history gap. Requires the matching explicit operation grant, events.read.v2, for scoped clients.

Ordinary command: `eventConsumerForget`. [Token scope definitions](token-permissions.md#eventconsumerforget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("eventConsumerForget", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `name` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "name": {
      "maxLength": 80,
      "type": "string"
    }
  },
  "required": [
    "name"
  ],
  "type": "object"
}
```

## frecency_event_consumer_read

Read durable events after a named consumer's last acknowledged cursor. Reading never acknowledges. Consumers are actor-namespaced for every non-owner. Feed types are filtered by grant epoch: legacy events.read/explicit/commandAudit holders never receive T2 change-feed types, events.read.v2/commandChangeFeed alone sees only journal-always metadata, both epochs see the full journal. Inspect historyGap before continuing.

Ordinary command: `eventConsumerRead`. [Token scope definitions](token-permissions.md#eventconsumerread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("eventConsumerRead", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `eventTypes` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 32, "minItems": 1} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `name` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `waitMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 30000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "eventTypes": {
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array",
      "uniqueItems": true
    },
    "limit": {
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "name": {
      "maxLength": 80,
      "type": "string"
    },
    "waitMilliseconds": {
      "maximum": 30000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [
    "name"
  ],
  "type": "object"
}
```

## frecency_event_consumers_list

List your actor-namespaced durable named event consumer cursors (owner sees all). Requires the matching explicit operation grant, events.read.v2, for scoped clients.

Ordinary command: `eventConsumersList`. [Token scope definitions](token-permissions.md#eventconsumerslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("eventConsumersList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_event_journal_configure

Adjust durable replay count, byte and age limits. Defaults are 2048 events, 8 MiB and 60 minutes. Lower limits immediately evict old history; limits persist across process death. Does not change native sensor/location subscriptions.

Ordinary command: `eventJournalConfigure`. [Token scope definitions](token-permissions.md#eventjournalconfigure). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("eventJournalConfigure", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `bufferBytes` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 33554432, "minimum": 65536} |
| `maximumEvents` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 16384, "minimum": 1} |
| `retentionMinutes` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1440, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "bufferBytes": {
      "maximum": 33554432,
      "minimum": 65536,
      "type": "integer"
    },
    "maximumEvents": {
      "maximum": 16384,
      "minimum": 1,
      "type": "integer"
    },
    "retentionMinutes": {
      "maximum": 1440,
      "minimum": 1,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_event_journal_read

Replay actual automation events after cursor in the required journalId epoch, filtered by grant epoch (legacy holders never receive T2 change-feed types; change-feed-only holders see journal-always metadata only). Optional exact eventTypes filters, bounded long polling and pagination work across every ordinary binding. Known content fields and location coordinates are stripped recursively before journaling. Inspect historyGap/lostEvents and per-event omitted markers. Current Android source access is rechecked before returning retained payloads.

Ordinary command: `eventJournalRead`. [Token scope definitions](token-permissions.md#eventjournalread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("eventJournalRead", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `cursor` | No | `integer` | `0` | See the complete schema below. {"maximum": 9007199254740991, "minimum": 0} |
| `eventTypes` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 32, "minItems": 1} |
| `journalId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `waitMilliseconds` | No | `integer` | `0` | See the complete schema below. {"maximum": 30000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "cursor": {
      "default": 0,
      "maximum": 9007199254740991,
      "minimum": 0,
      "type": "integer"
    },
    "eventTypes": {
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array",
      "uniqueItems": true
    },
    "journalId": {
      "maxLength": 36,
      "type": "string"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "waitMilliseconds": {
      "default": 0,
      "maximum": 30000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [
    "journalId"
  ],
  "type": "object"
}
```

## frecency_event_journal_status

Read durable automation-event replay epoch, cursors, retention and memory limits. Reading does not activate native subscriptions.

Ordinary command: `eventJournalStatus`. [Token scope definitions](token-permissions.md#eventjournalstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("eventJournalStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_file_index_rebuild

Rebuild the metadata-only file index from the enrolled roots: bounded walk (maximumFiles, depth 12, visited and time caps, truncation reported), symlinks never followed, hidden entries skipped, the Frecency config tree and protected private roots pruned on canonical paths. Explicit command.fileIndexRebuild grant only; no bundle includes rebuild. Search the result with frecency_search_query collection=files (files.read.v2).

Ordinary command: `fileIndexRebuild`. [Token scope definitions](token-permissions.md#fileindexrebuild). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("fileIndexRebuild", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_file_index_status

Read file-index status: enabled, enrolled roots with per-root state/counts, indexed entry count, build time, staleness and truncation. Metadata only; the index never stores file contents. Needs files.read.v2 or the explicit command.fileIndexStatus grant. Works in safe mode.

Ordinary command: `fileIndexStatus`. [Token scope definitions](token-permissions.md#fileindexstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("fileIndexStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_file_list

List one directory page in filesystem enumeration order. Follow hasMore with offset plus the returned item count; directory changes can alter enumeration order.

Ordinary command: `fileList`. [Token scope definitions](token-permissions.md#filelist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("fileList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `boolean` | `Not declared` | Maximum directory entries (1 to 500) or file bytes (1 to 262144). |
| `offset` | No | `boolean` | `Not declared` | Nonnegative byte offset, or directory entry offset. Defaults to zero. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "description": "Maximum directory entries (1 to 500) or file bytes (1 to 262144).",
      "type": "boolean"
    },
    "offset": {
      "description": "Nonnegative byte offset, or directory entry offset. Defaults to zero.",
      "type": "boolean"
    },
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    }
  },
  "required": [
    "path"
  ],
  "type": "object"
}
```

## frecency_file_manage

Stat, copy one regular file, move without overwrite, explicitly delete, or search accessible files by literal name substring. Recursive deletion is preflighted, bounded and refuses symlinks and credential ancestors. Search does not follow symlinks. Android filesystem access applies.

Ordinary command: `fileManage`. [Token scope definitions](token-permissions.md#filemanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("fileManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | stat, copy, move, delete or search. {"enum": ["stat", "copy", "move", "delete", "search"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `destination` | No | `string` | `Not declared` | New absolute path, copy/move only. Existing destinations are never overwritten. {"maxLength": 4096} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `maximumEntries` | No | `integer` | `10000` | See the complete schema below. {"maximum": 100000, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |
| `path` | Yes | `string` | `Not declared` | Absolute source file or directory path. {"maxLength": 4096} |
| `query` | No | `string` | `Not declared` | Literal case-insensitive name substring, search only. {"maxLength": 256} |
| `recursive` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "stat, copy, move, delete or search.",
      "enum": [
        "stat",
        "copy",
        "move",
        "delete",
        "search"
      ],
      "maxLength": 16,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "destination": {
      "description": "New absolute path, copy/move only. Existing destinations are never overwritten.",
      "maxLength": 4096,
      "type": "string"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "maximumEntries": {
      "default": 10000,
      "maximum": 100000,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    },
    "path": {
      "description": "Absolute source file or directory path.",
      "maxLength": 4096,
      "type": "string"
    },
    "query": {
      "description": "Literal case-insensitive name substring, search only.",
      "maxLength": 256,
      "type": "string"
    },
    "recursive": {
      "default": false,
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "path"
  ],
  "type": "object"
}
```

## frecency_file_mkdir

Create a directory wherever Frecency can write. Optionally create missing parents.

Ordinary command: `fileMkdir`. [Token scope definitions](token-permissions.md#filemkdir). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("fileMkdir", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `parents` | No | `boolean` | `Not declared` | Create missing parent directories. Defaults to false. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "parents": {
      "description": "Create missing parent directories. Defaults to false.",
      "type": "boolean"
    },
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    }
  },
  "required": [
    "path"
  ],
  "type": "object"
}
```

## frecency_file_read

Read a bounded binary file chunk as base64. Follow nextOffset until eof is true.

Ordinary command: `fileRead`. [Token scope definitions](token-permissions.md#fileread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("fileRead", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `boolean` | `Not declared` | Maximum directory entries (1 to 500) or file bytes (1 to 262144). |
| `offset` | No | `boolean` | `Not declared` | Nonnegative byte offset, or directory entry offset. Defaults to zero. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "description": "Maximum directory entries (1 to 500) or file bytes (1 to 262144).",
      "type": "boolean"
    },
    "offset": {
      "description": "Nonnegative byte offset, or directory entry offset. Defaults to zero.",
      "type": "boolean"
    },
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    }
  },
  "required": [
    "path"
  ],
  "type": "object"
}
```

## frecency_file_write

Create or explicitly overwrite a file at offset zero, or append a chunk only when offset equals its current size. Writing bytes does not directly execute them; changing watched app or configuration files can trigger reload and effects.

Ordinary command: `fileWrite`. [Token scope definitions](token-permissions.md#filewrite). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("fileWrite", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `dataBase64` | Yes | `string` | `Not declared` | Strict base64 file bytes, at most 262144 decoded bytes per chunk. |
| `offset` | No | `boolean` | `Not declared` | Nonnegative byte offset, or directory entry offset. Defaults to zero. |
| `overwrite` | No | `boolean` | `Not declared` | Allow replacing an existing file at offset zero. Defaults to false. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "dataBase64": {
      "description": "Strict base64 file bytes, at most 262144 decoded bytes per chunk.",
      "type": "string"
    },
    "offset": {
      "description": "Nonnegative byte offset, or directory entry offset. Defaults to zero.",
      "type": "boolean"
    },
    "overwrite": {
      "description": "Allow replacing an existing file at offset zero. Defaults to false.",
      "type": "boolean"
    },
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    }
  },
  "required": [
    "dataBase64",
    "path"
  ],
  "type": "object"
}
```

## frecency_find

Find one node by its stable semantic ID.

Ordinary command: `find`. [Token scope definitions](token-permissions.md#find). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("find", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from frecency_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "semanticId": {
      "description": "Stable Frecency semantic ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "semanticId"
  ],
  "type": "object"
}
```

## frecency_frecency_explain

Ranked launchable apps with the per-app score breakdown: score, rank, and components (launches, decayedLaunches, daysSinceLastUsed, foregroundMinutes, searchSelections, notifications, freqScore, recencyScore, fgScore, searchScore, notificationScore, burstScore, burstCapped, activeDays, boost, demotion, adjustment (negative-signal/cold-start/seasonal multiplier), pinned, tempPinned, dontLearn, excluded, hidden, archived) plus why-labels per app, suggestions (next-app strip prediction: package/kind/why/confidence), groups (aggregate frecency order), dockVariableSlot, and a shadowEval aggregate (walk-forward replay of the on-device launch log: Hit@4/8/16, MRR, regret, search-fallback, churn; aggregates only). Scoring is day-saturated with a capped two-timescale burst term. Launch counts derive from activity-resumed usage events over the configured window; without usage access scores fall back to pins/boosts/label with usageAvailable false. Eligible apps rank first (pins, then score); excluded apps follow, flagged. Optional query filters label/package. Non-owner daysSinceLastUsed/foregroundMinutes are whole units and scores are rounded to two decimals. Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.frecencyExplain or apps.read.v3.

Ordinary command: `frecencyExplain`. [Token scope definitions](token-permissions.md#frecencyexplain). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("frecencyExplain", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `includeHidden` | No | `boolean` | `Not declared` | Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"maximum": 512, "minimum": 1} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"maximum": 100000, "minimum": 0} |
| `query` | No | `string` | `Not declared` | Case-insensitive filter matched against the app label and its package name. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "includeHidden": {
      "description": "Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied.",
      "type": "boolean"
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "query": {
      "description": "Case-insensitive filter matched against the app label and its package name.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "type": "object"
}
```

## frecency_frecency_get

Read the effective frecency configuration with defaults merged: weights (frequency, recency, foreground, search, notification, burst), halfLifeDays, windowDays, pins (components, always first), tempPins (project tray with expiry), boosts, demotions, dontLearn, aliases, preset (stable/balanced/reactive/project) with effective burstCap/hysteresisMargin/churnBudgetPerDay, suggestionsEnabled, dockVariableSlotEnabled, chargingContext/bluetoothContext/calendarChip/unlockPageAutoSelect (opt-in, default off), negativeSignals/coldStartGrace/seasonalReactivation/providerConditionalRanking (default on), freeze window + frozen flag, tags, notes, smartGroups, savedSearches, exclusions (never on the frequent surface), archived (launcher-archived apps; see frecency_app_archive) and hidden (packages hidden from drawer, search, dock, group previews and catalogue), plus usageAvailable and signal availability. Pins/hidden are sensitive: needs explicit command.frecencyGet, launcher.read.v3 or launcher.edit.v4; launcher.read/v2 do not include it.

Ordinary command: `frecencyGet`. [Token scope definitions](token-permissions.md#frecencyget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("frecencyGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_frecency_update

Validated partial update of the frecency configuration; patch fields replace, absent fields keep, weights merge per-key. Bounds: weights 0..10, halfLifeDays 0.25..90, windowDays 1..90, pins at most 64, tempPins at most 32 {pin,expiresAtEpochMilliseconds,tray?}, boosts at most 256 at 0..10, demotions at most 256 at 0..1, dontLearn at most 512, aliases at most 256 lowercase-token->package, hysteresisMargin 0..2, churnBudgetPerDay 0..32, suggestionsEnabled/dockVariableSlotEnabled booleans, exclusions/hidden/archived at most 512 (archived entries {packageName,archivedAtEpochMilliseconds,androidArchiveRequested?}). 0.54/0.58 fields omitted when default/empty for downgrade compatibility. Tranche D fields: chargingContext, bluetoothContext, calendarChip, unlockPageAutoSelect, unlockPageRules[{pageId,hourStart,hourEnd,charging?,priority?}], negativeSignals, coldStartGrace, seasonalReactivation, freezeStartedAtEpochMilliseconds+freezeUntilEpochMilliseconds+freezeLabel (travel/project freeze: no learning, no decay), tags{package:[tag]}, notes{package:note}, smartGroups[{name,query}], savedSearches[{name,query}], providerConditionalRanking. Simulate/propose: include simulate:true in the patch to get the diff, proposalId and rank movement without saving; apply by resending without simulate. Unknown packages are allowed and flagged in unknownPackages (apps get installed later). Journaled for undo. Hide is presentation, not access control: hidden apps stay launchable by explicit component. Needs explicit command.frecencyUpdate or launcher.edit.v4. Blocked in safe mode.

Ordinary command: `frecencyUpdate`. [Token scope definitions](token-permissions.md#frecencyupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("frecencyUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `patch` | Yes | `object` | `Not declared` | Patch object: {simulate?, weights?, halfLifeDays?, windowDays?, pins?, tempPins?, boosts?, demotions?, dontLearn?, aliases?, preset?, hysteresisMargin?, churnBudgetPerDay?, suggestionsEnabled?, dockVariableSlotEnabled?, chargingContext?, bluetoothContext?, calendarChip?, unlockPageAutoSelect?, unlockPageRules?, negativeSignals?, coldStartGrace?, seasonalReactivation?, freezeStartedAtEpochMilliseconds?, freezeUntilEpochMilliseconds?, freezeLabel?, tags?, notes?, smartGroups?, savedSearches?, providerConditionalRanking?, exclusions?, hidden?, archived?}. At least one field. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "patch": {
      "description": "Patch object: {simulate?, weights?, halfLifeDays?, windowDays?, pins?, tempPins?, boosts?, demotions?, dontLearn?, aliases?, preset?, hysteresisMargin?, churnBudgetPerDay?, suggestionsEnabled?, dockVariableSlotEnabled?, chargingContext?, bluetoothContext?, calendarChip?, unlockPageAutoSelect?, unlockPageRules?, negativeSignals?, coldStartGrace?, seasonalReactivation?, freezeStartedAtEpochMilliseconds?, freezeUntilEpochMilliseconds?, freezeLabel?, tags?, notes?, smartGroups?, savedSearches?, providerConditionalRanking?, exclusions?, hidden?, archived?}. At least one field.",
      "type": "object"
    }
  },
  "required": [
    "patch"
  ],
  "type": "object"
}
```

## frecency_gestures_get

Read effective home gesture mappings (base, active profile override) for swipeUp, swipeDown, swipeLeft, swipeRight, doubleTapEmpty, longPressEmpty, twoFingerSwipeUp and twoFingerSwipeDown. Actions: none, openDrawer, openSearch, selectPage, switchProfile, launchApp, toggleDnd (fires only when the mapping was pinned by a DND-authorized save; config-file/backup mappings are inert), activateContextMode. Canvas swipes page (horizontal changes column, vertical changes row) whenever a neighbour page exists, yielding only to an explicit edgeOnly=false mapping; the drawer opens by swipe-up only from the dock/recents row, the bottom-edge zone, or the drawer button, never mid-canvas. Other gestures never fire over the dock, agent cards, chrome, or widgets (except bottom-zone swipeUp), nor over dialogs, the drawer, keyguard, editing or safe mode. Needs explicit command.gesturesGet, launcher.read.v4 or launcher.edit.v5.

Ordinary command: `gesturesGet`. [Token scope definitions](token-permissions.md#gesturesget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("gesturesGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_gestures_update

Validated partial update: patch {mappings?{<gesture>:{kind,pageId?,profileId?,component?,modeId?,edgeOnly?} or null to clear}}. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.gesturesUpdate or launcher.edit.v5; introducing or changing a toggleDnd mapping additionally needs the owner or explicit command.dndSet (launcher.edit.v5 alone is denied).

Ordinary command: `gesturesUpdate`. [Token scope definitions](token-permissions.md#gesturesupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("gesturesUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS; mismatch fails with config_revision_conflict. {"maxLength": 80} |
| `patch` | Yes | `object` | `Not declared` | Patch object with a mappings object keyed by gesture name. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS; mismatch fails with config_revision_conflict.",
      "maxLength": 80,
      "type": "string"
    },
    "patch": {
      "description": "Patch object with a mappings object keyed by gesture name.",
      "type": "object"
    }
  },
  "required": [
    "patch"
  ],
  "type": "object"
}
```

## frecency_grid_set

Replace the page grid used by every page. Reflow widget rectangles to fit, relocate collisions and remove overflow items in saved order. Return the saved grid and evictedWidgets with pageId/id records. Evicting app shortcuts leaves their apps installed.

Ordinary command: `gridSet`. [Token scope definitions](token-permissions.md#gridset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("gridSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `columns` | Yes | `integer` | `Not declared` | Grid columns for every page. {"maximum": 12, "minimum": 1} |
| `gapDp` | Yes | `integer` | `Not declared` | Gap between cells in density pixels. {"maximum": 64, "minimum": 0} |
| `outerPaddingDp` | Yes | `integer` | `Not declared` | Padding between the page edge and the grid in density pixels. {"maximum": 64, "minimum": 0} |
| `rows` | Yes | `integer` | `Not declared` | Grid rows for every page. {"maximum": 12, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "columns": {
      "description": "Grid columns for every page.",
      "maximum": 12,
      "minimum": 1,
      "type": "integer"
    },
    "gapDp": {
      "description": "Gap between cells in density pixels.",
      "maximum": 64,
      "minimum": 0,
      "type": "integer"
    },
    "outerPaddingDp": {
      "description": "Padding between the page edge and the grid in density pixels.",
      "maximum": 64,
      "minimum": 0,
      "type": "integer"
    },
    "rows": {
      "description": "Grid rows for every page.",
      "maximum": 12,
      "minimum": 1,
      "type": "integer"
    }
  },
  "required": [
    "columns",
    "rows",
    "gapDp",
    "outerPaddingDp"
  ],
  "type": "object"
}
```

## frecency_home_get

Read pages keyed by home alias, stable page ID, and H/V address, with each page's widget map.

Ordinary command: `homeGet`. [Token scope definitions](token-permissions.md#homeget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("homeGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_html_widget_renderer_crash

Crash one rendered HTML widget through Android's documented WebView test URL, then report the normal renderer-loss recovery through local logs.

Ordinary command: `htmlWidgetRendererCrash`. [Token scope definitions](token-permissions.md#htmlwidgetrenderercrash). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("htmlWidgetRendererCrash", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "widgetAddress"
  ],
  "type": "object"
}
```

## frecency_intent

Dispatch an Android activity or broadcast intent using the launcher app's permissions.

Ordinary command: `intent`. [Token scope definitions](token-permissions.md#intent). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("intent", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | Android intent action. {"maxLength": 2048} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `data` | No | `string` | `Not declared` | Optional absolute Android intent data URI, such as an HTTPS browser destination. {"maxLength": 2048} |
| `intentType` | Yes | `string` | `Not declared` | Intent dispatch mode: activity or broadcast. {"maxLength": 32} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "Android intent action.",
      "maxLength": 2048,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "data": {
      "description": "Optional absolute Android intent data URI, such as an HTTPS browser destination.",
      "maxLength": 2048,
      "type": "string"
    },
    "intentType": {
      "description": "Intent dispatch mode: activity or broadcast.",
      "maxLength": 32,
      "type": "string"
    }
  },
  "required": [
    "intentType",
    "action"
  ],
  "type": "object"
}
```

## frecency_intent_catalogue

Read-only intent catalogue as data: exported activities, deep-link intent filters (bounded resolution probes) or launcher shortcuts, optionally for one packageName, with query filter and paging. Discovery only; launching arbitrary exported activities is not granted by this tool. Package visibility is PackageManager-filtered (no QUERY_ALL_PACKAGES). Explicit command.intentCatalogue grant or apps.read.v2 only; apps.read is unchanged.

Ordinary command: `intentCatalogue`. [Token scope definitions](token-permissions.md#intentcatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("intentCatalogue", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `kind` | No | `string` | `Not declared` | exportedActivities (default), deepLinks or shortcuts. {"maxLength": 32} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |
| `packageName` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `query` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "kind": {
      "description": "exportedActivities (default), deepLinks or shortcuts.",
      "maxLength": 32,
      "type": "string"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    },
    "packageName": {
      "maxLength": 255,
      "type": "string"
    },
    "query": {
      "maxLength": 128,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_intent_typed

Send one explicit-component intent with typed extras (string/number/boolean/string-array, bounded). Owner-equivalent power: explicit command.intentTyped grant only, no bundle, denied to placed content; existing command.intent holders gain nothing. Flags are a closed allowlist (newTask, clearTop, singleTop); URI permission grants are never forwarded; components in Frecency's own package are refused; the target component must be exported.

Ordinary command: `intentTyped`. [Token scope definitions](token-permissions.md#intenttyped). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("intentTyped", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `component` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 512} |
| `dataUri` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 2048} |
| `extras` | No | `object` | `Not declared` | At most 16 typed extras: string (<=4096), number, boolean, or string array (<=16 x 512). |
| `flags` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 3} |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["activity", "broadcast"], "maxLength": 64} |
| `mimeType` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "maxLength": 256,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "component": {
      "maxLength": 512,
      "type": "string"
    },
    "dataUri": {
      "maxLength": 2048,
      "type": "string"
    },
    "extras": {
      "description": "At most 16 typed extras: string (<=4096), number, boolean, or string array (<=16 x 512).",
      "type": "object"
    },
    "flags": {
      "items": {
        "maxLength": 32,
        "type": "string"
      },
      "maxItems": 3,
      "type": "array"
    },
    "kind": {
      "enum": [
        "activity",
        "broadcast"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "mimeType": {
      "maxLength": 128,
      "type": "string"
    }
  },
  "required": [
    "kind",
    "component",
    "action"
  ],
  "type": "object"
}
```

## frecency_job_cancel

Cancel queued work or request interruption of running work. Cancellation never rolls back side effects or guarantees that Android stopped an operation. Read jobStatus for the final outcome.

Ordinary command: `jobCancel`. [Token scope definitions](token-permissions.md#jobcancel). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("jobCancel", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `jobId` | Yes | `string` | `Not declared` | Job ID from jobStart. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "jobId": {
      "description": "Job ID from jobStart.",
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "jobId"
  ],
  "type": "object"
}
```

## frecency_job_start

Persist and run one ordinary Frecency command asynchronously. Required idempotencyKey prevents duplicate submissions. Results survive disconnect and process death; interrupted work is never replayed automatically. Poll jobStatus for the original complete response including permission recovery. Jobs cannot start other jobs or change remote authentication.

Ordinary command: `jobStart`. [Token scope definitions](token-permissions.md#jobstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("jobStart", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `command` | Yes | `object` | `Not declared` | Full ordinary command with type and its fields, optionally autoRequestPermissions. |
| `idempotencyKey` | Yes | `string` | `Not declared` | Unique caller key; changed content with the same key conflicts. {"maxLength": 80} |
| `retentionHours` | No | `integer` | `168` | See the complete schema below. {"maximum": 720, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "command": {
      "description": "Full ordinary command with type and its fields, optionally autoRequestPermissions.",
      "type": "object"
    },
    "idempotencyKey": {
      "description": "Unique caller key; changed content with the same key conflicts.",
      "maxLength": 80,
      "type": "string"
    },
    "retentionHours": {
      "default": 168,
      "maximum": 720,
      "minimum": 1,
      "type": "integer"
    }
  },
  "required": [
    "command",
    "idempotencyKey"
  ],
  "type": "object"
}
```

## frecency_job_status

Read persisted job state and its full original command response. interrupted means outcome unknown after process loss. No automatic retry.

Ordinary command: `jobStatus`. [Token scope definitions](token-permissions.md#jobstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("jobStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `jobId` | Yes | `string` | `Not declared` | Job ID from jobStart. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "jobId": {
      "description": "Job ID from jobStart.",
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "jobId"
  ],
  "type": "object"
}
```

## frecency_jobs_list

List retained job metadata newest first. Includes queued/running/completed/failed/cancelled/interrupted state and cancellation requests; results are read separately with jobStatus.

Ordinary command: `jobsList`. [Token scope definitions](token-permissions.md#jobslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("jobsList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_launch_app

Launch an explicit app widget by semantic ID.

Ordinary command: `launchApp`. [Token scope definitions](token-permissions.md#launchapp). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("launchApp", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from frecency_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "semanticId": {
      "description": "Stable Frecency semantic ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "semanticId"
  ],
  "type": "object"
}
```

## frecency_launcher_catalogue

Read widget-library template packages (packageId, title, description, defaultSpan, heightMode), addable widget types, themes with the selected theme and its clean/modified/missing state, bundled/system/local font IDs and files, wallpaper files, and page/widget/title limits. Template source is not included; instantiate with frecency_add_widget packageId.

Ordinary command: `launcherCatalogue`. [Token scope definitions](token-permissions.md#launchercatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("launcherCatalogue", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_launcher_handoff

Acknowledge, release listener ownership and launch an installed Frecency release/debug package. Same-package requests do nothing. Verify the target after reconnecting; failed startup retries the original listener configuration.

Ordinary command: `launcherHandoff`. [Token scope definitions](token-permissions.md#launcherhandoff). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("launcherHandoff", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `packageName` | Yes | `string` | `Not declared` | Installed Android package name. {"maxLength": 255} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "packageName": {
      "description": "Installed Android package name.",
      "maxLength": 255,
      "type": "string"
    }
  },
  "required": [
    "packageName"
  ],
  "type": "object"
}
```

## frecency_launcher_logs_tail

Tail launcher logs, newest first, parsed and redacted at read time (auth URLs, signed-URL parameters, emails, phone numbers, tskey/JWT/bearer values and absolute paths are stripped). diagnostics.read. Filters: minLevel debug|info|warn|error, component exact, eventContains substring, since ISO instant.

Ordinary command: `launcherLogsTail`. [Token scope definitions](token-permissions.md#launcherlogstail). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("launcherLogsTail", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `component` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `eventContains` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `maxBytes` | No | `integer` | `65536` | See the complete schema below. {"maximum": 262144, "minimum": 4096} |
| `maxLines` | No | `integer` | `100` | See the complete schema below. {"maximum": 500, "minimum": 1} |
| `minLevel` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 16} |
| `since` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "component": {
      "maxLength": 64,
      "type": "string"
    },
    "eventContains": {
      "maxLength": 64,
      "type": "string"
    },
    "maxBytes": {
      "default": 65536,
      "maximum": 262144,
      "minimum": 4096,
      "type": "integer"
    },
    "maxLines": {
      "default": 100,
      "maximum": 500,
      "minimum": 1,
      "type": "integer"
    },
    "minLevel": {
      "maxLength": 16,
      "type": "string"
    },
    "since": {
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_layout_apply

Apply 1 to 64 layout operations (pageCreate/pageDelete/pageRename/pageMove/pageLock/setHomePage, widgetAdd html/appGroup/suggestions/categories, widgetDelete/widgetPatch/widgetMove/widgetResize, gridSet, themeApply, selectPage) as one atomic save: in-memory transform, strict whole-result validation, mandatory expectedConfigRevision CAS (mismatch returns config_revision_conflict and saves nothing), one undo entry. dryRun returns the redacted diff against the CAS base and writes nothing. Any invalid operation saves nothing and names its index. Provider-widget add is excluded (owner bind approval is not atomic). Each operation is re-checked against its own command grant; needs explicit command.layoutApply or launcher.edit.v3.

Ordinary command: `layoutApply`. [Token scope definitions](token-permissions.md#layoutapply). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("layoutApply", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `dryRun` | No | `boolean` | `Not declared` | Preview only: return diff, write nothing. Defaults to false. |
| `expectedConfigRevision` | Yes | `string` | `Not declared` | Mandatory CAS: structural configRevision the batch was planned against. {"maxLength": 128} |
| `operations` | Yes | `array` | `Not declared` | Layout operation objects, each {op, ...fields of the equivalent single command}. {"maxItems": 64, "minItems": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "dryRun": {
      "description": "Preview only: return diff, write nothing. Defaults to false.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "description": "Mandatory CAS: structural configRevision the batch was planned against.",
      "maxLength": 128,
      "type": "string"
    },
    "operations": {
      "description": "Layout operation objects, each {op, ...fields of the equivalent single command}.",
      "items": {
        "type": "object"
      },
      "maxItems": 64,
      "minItems": 1,
      "type": "array"
    }
  },
  "required": [
    "operations",
    "expectedConfigRevision"
  ],
  "type": "object"
}
```

## frecency_lifecycle_status

Lifecycle health: listener state, watchdog last check/restarts/degraded, config/journal state and token expiry counts. Needs lifecycle.read or explicit grant.

Ordinary command: `lifecycleStatus`. [Token scope definitions](token-permissions.md#lifecyclestatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("lifecycleStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_limits_get

Read launcher resource limits with the config revision. launcher.read.v5. Works in safe mode.

Ordinary command: `limitsGet`. [Token scope definitions](token-permissions.md#limitsget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("limitsGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_limits_set

Update launcher resource limits. Sensitive and owner-only: explicit grants are inert for scoped tokens. fields: maxConfigBytes, maxComponentCharacters, maxHtmlWidgetDocumentBytes, maxHtmlWidgetsPerPage, maxIdentifierCharacters, maxPages, maxTextCharacters, maxTitleCharacters, maxWidgetsPerPage. Whole-config validation applies, so existing content must still fit. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `limitsSet`. [Token scope definitions](token-permissions.md#limitsset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("limitsSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `fields` | Yes | `object` | `Not declared` | Partial limits fields; unknown keys rejected. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "maxLength": 128,
      "type": "string"
    },
    "fields": {
      "description": "Partial limits fields; unknown keys rejected.",
      "type": "object"
    }
  },
  "required": [
    "fields"
  ],
  "type": "object"
}
```

## frecency_listener_heal

Manually rebind both control listeners to the configured address/ports (never widening the bind, auth interlock unchanged) and return listener health. The watchdog already heals automatically with bounded backoff and a crash-loop degraded state; this is the explicit retry. Explicit grant only.

Ordinary command: `listenerHeal`. [Token scope definitions](token-permissions.md#listenerheal). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("listenerHeal", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_listener_keepalive_get

Read whether the foreground-service keepalive that holds Frecency at foreground importance for the MCP and WebSocket listeners is enabled, whether it is running, and whether the listeners themselves are up. The keepalive only protects the process; the listeners live in the home activity.

Ordinary command: `listenerKeepaliveGet`. [Token scope definitions](token-permissions.md#listenerkeepaliveget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("listenerKeepaliveGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_listener_keepalive_set

Enable or disable the foreground-service keepalive (ongoing notification) that keeps the MCP and WebSocket listeners reachable while other apps are foreground. Disabling stops the service immediately and persists; Android may then kill the listeners until Home is reopened. Enabling starts it while the listeners are up. Also available in control settings and from the notification Stop action.

Ordinary command: `listenerKeepaliveSet`. [Token scope definitions](token-permissions.md#listenerkeepaliveset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("listenerKeepaliveSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `enabled` | Yes | `boolean` | `Not declared` | True to keep the listeners reachable in the background, false to opt out. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "enabled": {
      "description": "True to keep the listeners reachable in the background, false to opt out.",
      "type": "boolean"
    }
  },
  "required": [
    "enabled"
  ],
  "type": "object"
}
```

## frecency_listener_status

Control listener status: configured vs applied vs live accepting per plane (websocket/mcp/http), bind refusal for non-loopback, keepalive, watchdog, tsnetSplitBrain (tailnet node running while a loopback listener is dead) and remote-auth booleans. No file paths. diagnostics.read; works in safe mode.

Ordinary command: `listenerStatus`. [Token scope definitions](token-permissions.md#listenerstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("listenerStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_logging_get

Read launcher logging configuration (level, retention, size cap) with the config revision. launcher.read.v5. Works in safe mode.

Ordinary command: `loggingGet`. [Token scope definitions](token-permissions.md#loggingget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("loggingGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_logging_set

Update launcher logging configuration. launcher.edit.v6. fields: level debug|info|warn|error, retentionDays 1..90, maxTotalBytes 65536..134217728. Hard caps are enforced server-side. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `loggingSet`. [Token scope definitions](token-permissions.md#loggingset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("loggingSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `fields` | Yes | `object` | `Not declared` | Partial logging fields; unknown keys rejected. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "maxLength": 128,
      "type": "string"
    },
    "fields": {
      "description": "Partial logging fields; unknown keys rejected.",
      "type": "object"
    }
  },
  "required": [
    "fields"
  ],
  "type": "object"
}
```

## frecency_long_press

Long press one semantic ID.

Ordinary command: `longPress`. [Token scope definitions](token-permissions.md#longpress). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("longPress", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from frecency_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "semanticId": {
      "description": "Stable Frecency semantic ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "semanticId"
  ],
  "type": "object"
}
```

## frecency_muse_open

Open Muse: launch; shareText/processText to Muse's exported handlers when one exists; deepLink expands the owner-configured template (bridgesUpdate muse{deepLinkTemplate}) with chatId/text and resolves it package-pinned to Muse only; dictate starts the system speech recognizer and hands the transcript to Muse; askNotification posts Frecency's Ask-Muse notification (type/dictate/open actions). Every unavailable surface falls back to a plain launch or reports why, never a claimed success. Requires the Muse bridge enabled on the phone. Explicit command.museOpen grant only.

Ordinary command: `museOpen`. [Token scope definitions](token-permissions.md#museopen). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("museOpen", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["launch", "shareText", "processText", "deepLink", "dictate", "askNotification"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `chatId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `text` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "launch",
        "shareText",
        "processText",
        "deepLink",
        "dictate",
        "askNotification"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "chatId": {
      "maxLength": 128,
      "type": "string"
    },
    "text": {
      "maxLength": 8192,
      "type": "string"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_muse_status

Muse app presence as verified at runtime: installed, version, launchable, exported SEND/PROCESS_TEXT/VIEW handlers in the Muse package, bridge enabled, whether an owner-configured chat deep-link template is set, dictation recognizer availability and Ask-Muse notification state. No Muse API or deep-link scheme is assumed or invented: deep links use only the owner's template, resolved package-pinned. Explicit command.museStatus grant only.

Ordinary command: `museStatus`. [Token scope definitions](token-permissions.md#musestatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("museStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_native_data_status

Discover direct Android data resources, columns, operations and permission state. No UI automation or root.

Ordinary command: `nativeDataStatus`. [Token scope definitions](token-permissions.md#nativedatastatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("nativeDataStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_notification_manage

Dismiss or snooze an active notification, or submit a free-form inline reply (messaging: the reply is sent as the owner) through a short-lived bound action token from notificationsList.actions. Dismiss/snooze require the app to be action-allowed and reply requires it to be reply-allowed in the private per-app notification policy, plus the phone-only second gate; Android listener access alone is not sufficient. Submission does not confirm remote delivery.

Ordinary command: `notificationManage`. [Token scope definitions](token-permissions.md#notificationmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("notificationManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | dismiss, snooze or reply. {"enum": ["dismiss", "snooze", "reply"], "maxLength": 16} |
| `actionToken` | No | `string` | `Not declared` | Single-use action token supporting inline reply; reply only. {"maxLength": 128} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `durationMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 604800000, "minimum": 1000} |
| `notificationKey` | No | `string` | `Not declared` | Exact key from notificationsList; dismiss/snooze only. {"maxLength": 4096} |
| `text` | No | `string` | `Not declared` | Nonblank reply text; reply only. {"maxLength": 4096} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "dismiss, snooze or reply.",
      "enum": [
        "dismiss",
        "snooze",
        "reply"
      ],
      "maxLength": 16,
      "type": "string"
    },
    "actionToken": {
      "description": "Single-use action token supporting inline reply; reply only.",
      "maxLength": 128,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "durationMilliseconds": {
      "maximum": 604800000,
      "minimum": 1000,
      "type": "integer"
    },
    "notificationKey": {
      "description": "Exact key from notificationsList; dismiss/snooze only.",
      "maxLength": 4096,
      "type": "string"
    },
    "text": {
      "description": "Nonblank reply text; reply only.",
      "maxLength": 4096,
      "type": "string"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_notifications_important

Narrow important-notifications projection: policy-filtered (metadata-only by default, full only for owner-opted apps, hidden apps excluded), no action tokens. Placed widgets may call it only when their widget address is owner-enrolled in Privileged settings; other actors need the explicit command.notificationsImportant grant. Requires the phone-only notification gate.

Ordinary command: `notificationsImportant`. [Token scope definitions](token-permissions.md#notificationsimportant). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("notificationsImportant", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 50, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "maximum": 50,
      "minimum": 1,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_notifications_list

Read current notifications directly through the enabled notification listener, including bounded text and short-lived action tokens.

Ordinary command: `notificationsList`. [Token scope definitions](token-permissions.md#notificationslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("notificationsList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_open_automation_setup

Open the native Frecency Automation access sheet so the phone owner can grant the Android access a denied action needs.

Ordinary command: `openAutomationSetup`. [Token scope definitions](token-permissions.md#openautomationsetup). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("openAutomationSetup", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_own_shortcuts_publish

Publish Frecency's own dynamic shortcuts (closed kinds: home, drawer, askMuse, askMuseVoice, askMuseType, shareInbox, bridges) or clear them with an empty list. Owner-only and non-delegable. Shortcut intents carry only the closed kind; no caller text or arbitrary component can ride a published shortcut.

Ordinary command: `ownShortcutsPublish`. [Token scope definitions](token-permissions.md#ownshortcutspublish). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("ownShortcutsPublish", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `shortcuts` | Yes | `array` | `Not declared` | See the complete schema below. {"maxItems": 8} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "shortcuts": {
      "items": {
        "additionalProperties": false,
        "properties": {
          "id": {
            "maxLength": 64,
            "type": "string"
          },
          "kind": {
            "enum": [
              "home",
              "drawer",
              "askMuse",
              "askMuseVoice",
              "askMuseType",
              "shareInbox",
              "bridges"
            ],
            "maxLength": 64,
            "type": "string"
          },
          "label": {
            "maxLength": 48,
            "type": "string"
          }
        },
        "required": [
          "id",
          "kind",
          "label"
        ],
        "type": "object"
      },
      "maxItems": 8,
      "type": "array"
    }
  },
  "required": [
    "shortcuts"
  ],
  "type": "object"
}
```

## frecency_package_info

Read installed version and launch component through Android PackageManager without shell privileges.

Ordinary command: `packageInfo`. [Token scope definitions](token-permissions.md#packageinfo). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("packageInfo", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `packageName` | Yes | `string` | `Not declared` | Installed Android package name. {"maxLength": 255} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "packageName": {
      "description": "Installed Android package name.",
      "maxLength": 255,
      "type": "string"
    }
  },
  "required": [
    "packageName"
  ],
  "type": "object"
}
```

## frecency_page_manage

Page structure management. action create: optional pageId reference page (default selected), title, axis horizontal|vertical (default horizontal) and side before|after (default after); the new empty page is selected. delete: pageId and confirm true; refuses the last page, a locked page, or a page containing a locked widget; widgets on the page are deleted with it. rename: pageId and title. move: pageId and direction left|right|up|down, swapping with the neighbouring page. lock: pageId and locked. setHome: pageId. Locked pages refuse rename, move and delete. Blocked in safe mode. Returns the page record with address, position, lock, home/selected state and counts. Page moves change widget addresses; rediscover them with frecency_home_get.

Ordinary command: `pageManage`. [Token scope definitions](token-permissions.md#pagemanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("pageManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | One of create, delete, rename, move, lock, or setHome. {"enum": ["create", "delete", "rename", "move", "lock", "setHome"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `axis` | No | `string` | `Not declared` | pageManage create axis: horizontal or vertical. Defaults to horizontal. {"maxLength": 32} |
| `confirm` | No | `boolean` | `Not declared` | Must be true for destructive actions (page/widget delete, replacing a library package). |
| `direction` | No | `string` | `Not declared` | pageManage move direction: left, right, up, or down. {"maxLength": 32} |
| `locked` | No | `boolean` | `Not declared` | New lock state. Required for pageManage lock; optional patch field for widgetManage. |
| `pageId` | No | `string` | `Not declared` | Stable Frecency page ID from frecency_snapshot. {"maxLength": 256} |
| `side` | No | `string` | `Not declared` | pageManage create side: before or after the rail extremity. Defaults to after. {"maxLength": 32} |
| `title` | No | `string` | `Not declared` | Optional appGroup/categories label. Omit it to use the default label. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "One of create, delete, rename, move, lock, or setHome.",
      "enum": [
        "create",
        "delete",
        "rename",
        "move",
        "lock",
        "setHome"
      ],
      "maxLength": 32,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "axis": {
      "description": "pageManage create axis: horizontal or vertical. Defaults to horizontal.",
      "maxLength": 32,
      "type": "string"
    },
    "confirm": {
      "description": "Must be true for destructive actions (page/widget delete, replacing a library package).",
      "type": "boolean"
    },
    "direction": {
      "description": "pageManage move direction: left, right, up, or down.",
      "maxLength": 32,
      "type": "string"
    },
    "locked": {
      "description": "New lock state. Required for pageManage lock; optional patch field for widgetManage.",
      "type": "boolean"
    },
    "pageId": {
      "description": "Stable Frecency page ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    },
    "side": {
      "description": "pageManage create side: before or after the rail extremity. Defaults to after.",
      "maxLength": 32,
      "type": "string"
    },
    "title": {
      "description": "Optional appGroup/categories label. Omit it to use the default label.",
      "maxLength": 8192,
      "type": "string"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_policy_confirm

Approve or deny a pending policy owner-confirmation. Phone UI only; approvals are single-use, bound to the exact actor and canonical arguments, and expire in 120 seconds.

Ordinary command: `policyConfirm`. [Token scope definitions](token-permissions.md#policyconfirm). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("policyConfirm", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `confirmationId` | Yes | `string` | `Not declared` | Pending confirmation id. {"maxLength": 64} |
| `decision` | Yes | `string` | `Not declared` | approve or deny. {"enum": ["approve", "deny"]} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "confirmationId": {
      "description": "Pending confirmation id.",
      "maxLength": 64,
      "type": "string"
    },
    "decision": {
      "description": "approve or deny.",
      "enum": [
        "approve",
        "deny"
      ],
      "type": "string"
    }
  },
  "required": [
    "confirmationId",
    "decision"
  ],
  "type": "object"
}
```

## frecency_policy_get

Read the owner policy document (restrict-only rules), its revision, degraded state and pending confirmations. Owner only; policy state is private and excluded from backup, sync and undo.

Ordinary command: `policyGet`. [Token scope definitions](token-permissions.md#policyget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("policyGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_policy_simulate

Dry-run/explain a policy decision for a command type or automation action, optionally as another actor kind with hypothetical context overrides or a hypothetical document. Overrides are labelled hypothetical and can never authorise a real call. Owner only.

Ordinary command: `policySimulate`. [Token scope definitions](token-permissions.md#policysimulate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("policySimulate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | No | `string` | `Not declared` | Automation action to simulate. {"maxLength": 80} |
| `actorId` | No | `string` | `Not declared` | Actor id to simulate as. {"maxLength": 128} |
| `actorKind` | No | `string` | `Not declared` | Actor kind to simulate as (closed enum); default caller. {"maxLength": 40} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `commandType` | No | `string` | `Not declared` | Command type to simulate. {"maxLength": 80} |
| `contextOverrides` | No | `object` | `Not declared` | Hypothetical context: minutesOfDay, dayOfWeek, screenOn, keyguardLocked, phoneInHand, foregroundPackage, activeProfileId, activeContextModeId, charging, batteryPercent, safeMode. |
| `document` | No | `object` | `Not declared` | Hypothetical policy document instead of the stored one. |
| `recordDryRun` | No | `boolean` | `Not declared` | Record this simulation as the bound dry run for a later dryRunFirst requirement (same actor/arguments). |
| `request` | No | `object` | `Not declared` | Request arguments for selector and binding checks. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "Automation action to simulate.",
      "maxLength": 80,
      "type": "string"
    },
    "actorId": {
      "description": "Actor id to simulate as.",
      "maxLength": 128,
      "type": "string"
    },
    "actorKind": {
      "description": "Actor kind to simulate as (closed enum); default caller.",
      "maxLength": 40,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "commandType": {
      "description": "Command type to simulate.",
      "maxLength": 80,
      "type": "string"
    },
    "contextOverrides": {
      "description": "Hypothetical context: minutesOfDay, dayOfWeek, screenOn, keyguardLocked, phoneInHand, foregroundPackage, activeProfileId, activeContextModeId, charging, batteryPercent, safeMode.",
      "type": "object"
    },
    "document": {
      "description": "Hypothetical policy document instead of the stored one.",
      "type": "object"
    },
    "recordDryRun": {
      "description": "Record this simulation as the bound dry run for a later dryRunFirst requirement (same actor/arguments).",
      "type": "boolean"
    },
    "request": {
      "description": "Request arguments for selector and binding checks.",
      "type": "object"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_policy_update

Replace the owner policy document under compare-and-swap: expectedRevision must match the current revision from frecency_policy_get. Rules only ever restrict existing grants; they cannot grant or widen access. Owner only; emergencyDisabled is sensitive admin (owner token allowed).

Ordinary command: `policyUpdate`. [Token scope definitions](token-permissions.md#policyupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("policyUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `document` | Yes | `object` | `Not declared` | {version:1, emergencyDisabled?, rules:[{id, effect:deny\|require\|allow, enabled?, commands?, families?, actions?, actors?{kinds,ids}, when?, require?, reason?}]}. Closed vocabularies; at most 64 rules. |
| `expectedRevision` | Yes | `string` | `Not declared` | Current policy revision (sha256:...) for CAS. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "document": {
      "description": "{version:1, emergencyDisabled?, rules:[{id, effect:deny|require|allow, enabled?, commands?, families?, actions?, actors?{kinds,ids}, when?, require?, reason?}]}. Closed vocabularies; at most 64 rules.",
      "type": "object"
    },
    "expectedRevision": {
      "description": "Current policy revision (sha256:...) for CAS.",
      "maxLength": 80,
      "type": "string"
    }
  },
  "required": [
    "document",
    "expectedRevision"
  ],
  "type": "object"
}
```

## frecency_policy_validate

Validate a candidate policy document without storing it: errors, warnings (including automation-action twins a command rule does not cover) and the revision it would have. Owner only.

Ordinary command: `policyValidate`. [Token scope definitions](token-permissions.md#policyvalidate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("policyValidate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `document` | Yes | `object` | `Not declared` | Candidate policy document. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "document": {
      "description": "Candidate policy document.",
      "type": "object"
    }
  },
  "required": [
    "document"
  ],
  "type": "object"
}
```

## frecency_privileged_get

Read privileged surface state: accessibility/notification/Shizuku gates and epochs, dormant-holder suspension, and the per-app notification policy with migration proposals. Owner-only and non-delegable: explicit command.privilegedGet grants are inert. Works in safe mode.

Ordinary command: `privilegedGet`. [Token scope definitions](token-permissions.md#privilegedget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("privilegedGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_privileged_update

Update privileged surface state. Owner-only. Gate enablement, dormant-holder reaffirmation and reset are phone-only enrolment acts refused for owner tokens and jobs; notification policy is sensitive admin (owner token allowed). patch fields: reset, accessibility{enabled}, notification{enabled}, shizuku{enabled}, notificationPolicy{defaultMode,apps,replyAllowedApps,actionAllowedApps,mediaAllowedApps,importantWidgetAddresses}, reaffirmHolders (feature:holder ids). Optional expectedRevision CAS from privilegedGet. Enabling a gate bumps its dormant-grant epoch: pre-existing scoped holders are suspended until reaffirmed on the phone.

Ordinary command: `privilegedUpdate`. [Token scope definitions](token-permissions.md#privilegedupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("privilegedUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `fieldClass` | No | `string` | `Not declared` | Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only. {"maxLength": 16} |
| `patch` | Yes | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedRevision": {
      "maxLength": 80,
      "type": "string"
    },
    "fieldClass": {
      "description": "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only.",
      "maxLength": 16,
      "type": "string"
    },
    "patch": {
      "type": "object"
    }
  },
  "required": [
    "patch"
  ],
  "type": "object"
}
```

## frecency_profile_switch

Switch the active profile in one journaled config revision: active profile, its selected/home page and its theme apply together. dryRun returns the diff and writes nothing. Optional expectedConfigRevision CAS. Emits profileChanged. Blocked in safe mode unless dryRun. Needs explicit command.profileSwitch or launcher.edit.v5.

Ordinary command: `profileSwitch`. [Token scope definitions](token-permissions.md#profileswitch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("profileSwitch", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `dryRun` | No | `boolean` | `Not declared` | Preview only: return diff, write nothing. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `profileId` | Yes | `string` | `Not declared` | Profile id to activate. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "dryRun": {
      "description": "Preview only: return diff, write nothing.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "maxLength": 80,
      "type": "string"
    },
    "profileId": {
      "description": "Profile id to activate.",
      "maxLength": 80,
      "type": "string"
    }
  },
  "required": [
    "profileId"
  ],
  "type": "object"
}
```

## frecency_profiles_list

List layout profiles (named views over the shared page set): id, title, pageIds, homePageId, selectedPageId, optional themeId/dock/gesture overrides, active profile, unassigned pages, and whether profiles are materialized (absent namespace means one implicit all-pages default profile). Pages outside the active profile are hidden from paging but remain editable; explicit selectPage to a hidden page still renders it. Needs explicit command.profilesList, launcher.read.v4 or launcher.edit.v5.

Ordinary command: `profilesList`. [Token scope definitions](token-permissions.md#profileslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("profilesList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_profiles_update

Validated partial update: patch {upsert?[profile], delete?[profileId], activeProfileId?, saveCurrentAs?{id,title}}. First update materializes the implicit default profile. Deleting the active profile requires setting another active profile in the same patch; deleting every profile is rejected. Profile pageIds must exist; unassigned pages stay listed, never silently dropped. An upsert removing the selected/home page repairs the top-level selection into the active profile. Introducing a toggleDnd gesture override additionally needs the owner or explicit command.dndSet. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.profilesUpdate or launcher.edit.v5.

Ordinary command: `profilesUpdate`. [Token scope definitions](token-permissions.md#profilesupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("profilesUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `patch` | Yes | `object` | `Not declared` | Patch object: upsert, delete, activeProfileId, saveCurrentAs. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "maxLength": 80,
      "type": "string"
    },
    "patch": {
      "description": "Patch object: upsert, delete, activeProfileId, saveCurrentAs.",
      "type": "object"
    }
  },
  "required": [
    "patch"
  ],
  "type": "object"
}
```

## frecency_provider_catalogue

List installed Android app-widget providers with provider component, package, label, description, minimum and target-cell sizes, and configurable/reconfigurable flags. Optional query filters on label and package; offset/limit page the result (follow nextOffset while hasMore).

Ordinary command: `providerCatalogue`. [Token scope definitions](token-permissions.md#providercatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("providerCatalogue", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"maximum": 512, "minimum": 1} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"maximum": 100000, "minimum": 0} |
| `query` | No | `string` | `Not declared` | Case-insensitive filter matched against the app label and its package name. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "query": {
      "description": "Case-insensitive filter matched against the app label and its package name.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "type": "object"
}
```

## frecency_provider_manage

action add: provider component from frecency_provider_catalogue, optional pageId (default selected) and title. Binding or provider configuration may need the phone owner's approval, so the result state is added, bind_approval_pending or configuration_pending; verify with frecency_home_get before claiming the widget exists. Only one provider add may be pending. action reconfigure: widgetAddress of a provider widget with a configuration activity; opens it on the phone and reports configuration_pending. Locked pages/widgets refuse. The echoed provider component (and default title on add) is null for a hidden provider without hidden authority. Blocked in safe mode.

Ordinary command: `providerManage`. [Token scope definitions](token-permissions.md#providermanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("providerManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | One of add or reconfigure. {"enum": ["add", "reconfigure"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `pageId` | No | `string` | `Not declared` | Stable Frecency page ID from frecency_snapshot. {"maxLength": 256} |
| `provider` | No | `string` | `Not declared` | Provider component from frecency_provider_catalogue, such as com.example/com.example.WidgetProvider. {"maxLength": 512} |
| `title` | No | `string` | `Not declared` | Optional appGroup/categories label. Omit it to use the default label. {"maxLength": 8192} |
| `widgetAddress` | No | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "One of add or reconfigure.",
      "enum": [
        "add",
        "reconfigure"
      ],
      "maxLength": 32,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "pageId": {
      "description": "Stable Frecency page ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    },
    "provider": {
      "description": "Provider component from frecency_provider_catalogue, such as com.example/com.example.WidgetProvider.",
      "maxLength": 512,
      "type": "string"
    },
    "title": {
      "description": "Optional appGroup/categories label. Omit it to use the default label.",
      "maxLength": 8192,
      "type": "string"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_remote_access_info

Read the verified caller identity, effective grants, expiresAt and requestsPerMinute. Local owner bindings need no bearer token. Does not return credentials or verifiers.

Ordinary command: `remoteAccessInfo`. [Token scope definitions](token-permissions.md#remoteaccessinfo). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("remoteAccessInfo", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_remote_auth_disable

Pause remote access: every remote caller is refused (fail closed, never headerless) while the verifier and all access tokens are retained intact for resume. Pausing never requires revoking tokens; only clearing authentication on the phone does.

Ordinary command: `remoteAuthDisable`. [Token scope definitions](token-permissions.md#remoteauthdisable). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("remoteAuthDisable", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_remote_auth_enable

Resume remote access: require the existing phone-configured bearer authentication and access tokens (kept intact while paused) on both remote control planes.

Ordinary command: `remoteAuthEnable`. [Token scope definitions](token-permissions.md#remoteauthenable). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("remoteAuthEnable", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_remote_auth_status

Read remote WebSocket and MCP bearer-auth state without exposing its verifier.

Ordinary command: `remoteAuthStatus`. [Token scope definitions](token-permissions.md#remoteauthstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("remoteAuthStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_remote_tokens

Remote access-token administration. Explicit command/action grants can delegate these operations. Creating/updating/rotating credentials can confer full owner authority. catalog lists finite permission grants. list returns metadata; create requires name and permissions and returns its generated token once. update requires id and optional name/permissions/enabled/expiry/rate rules; rotate requires id and returns a replacement token once, invalidating the previous secret immediately; revoke requires id. Optional expiresAt is epoch milliseconds (0 means none), requestsPerMinute is 0..10000 (0 means unlimited). Authentication must be enabled before a remote caller creates tokens; the phone owner may administer tokens while paused. Pausing authentication (remoteAuthDisable / MCP tile) keeps every token intact and refuses all remote callers until resumed; only clearing authentication on the phone requires revoking tokens first. Local owner bindings, full-owner credentials and explicit remoteTokens operation grants can administer tokens.

Ordinary command: `remoteTokens`. [Token scope definitions](token-permissions.md#remotetokens). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("remoteTokens", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["catalog", "list", "create", "update", "revoke", "rotate"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `enabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `expiresAt` | No | `integer` | `Not declared` | Expiry in epoch milliseconds. Zero means no expiry. {"maximum": 9223372036854775807, "minimum": 0} |
| `id` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 16, "pattern": "^[a-f0-9]{16}$"} |
| `name` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80, "minLength": 1} |
| `permissions` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 4096, "minItems": 1} |
| `requestsPerMinute` | No | `integer` | `Not declared` | Accepted commands per rolling minute across all entrypoints. Zero means unlimited. {"maximum": 10000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "catalog",
        "list",
        "create",
        "update",
        "revoke",
        "rotate"
      ],
      "maxLength": 16,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "enabled": {
      "type": "boolean"
    },
    "expiresAt": {
      "description": "Expiry in epoch milliseconds. Zero means no expiry.",
      "maximum": 9223372036854775807,
      "minimum": 0,
      "type": "integer"
    },
    "id": {
      "maxLength": 16,
      "pattern": "^[a-f0-9]{16}$",
      "type": "string"
    },
    "name": {
      "maxLength": 80,
      "minLength": 1,
      "type": "string"
    },
    "permissions": {
      "items": {
        "description": "Exact known grant ID from remoteTokens catalog.",
        "maxLength": 256,
        "type": "string"
      },
      "maxItems": 4096,
      "minItems": 1,
      "type": "array",
      "uniqueItems": true
    },
    "requestsPerMinute": {
      "description": "Accepted commands per rolling minute across all entrypoints. Zero means unlimited.",
      "maximum": 10000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_request_device_access

Ask the phone owner to grant one deviceAccess requirement from automationStatus. Posts a targeted notification and consent prompt. Never grants automatically or retries the blocked operation. Read state and notificationPosted before telling the user to check the phone.

Ordinary command: `requestDeviceAccess`. [Token scope definitions](token-permissions.md#requestdeviceaccess). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("requestDeviceAccess", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `requirementId` | Yes | `string` | `Not declared` | Exact requirement ID from automationStatus.deviceAccess.requirements. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "requirementId": {
      "description": "Exact requirement ID from automationStatus.deviceAccess.requirements.",
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [
    "requirementId"
  ],
  "type": "object"
}
```

## frecency_resource_control

Stop one resource: target widget disables future configuration work. Supply target, id and pageId. target activation is the explicit owner-only activation action: units lists exact inactive unit keys (widget:<id> from automationStatus.inactiveUnitDetails) to pin; expectedHashes maps each unit key to the currentHash reviewed and refuses the whole request if a unit changed since review; scoped tokens and placed content can never activate, and saving configuration never pins. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `resourceControl`. [Token scope definitions](token-permissions.md#resourcecontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("resourceControl", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedHashes` | No | `object` | `Not declared` | See the complete schema below. |
| `id` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `pageId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `target` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["widget", "activation"]} |
| `units` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 512, "minItems": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedHashes": {
      "additionalProperties": {
        "maxLength": 64,
        "type": "string"
      },
      "type": "object"
    },
    "id": {
      "maxLength": 160,
      "type": "string"
    },
    "pageId": {
      "maxLength": 80,
      "type": "string"
    },
    "target": {
      "enum": [
        "widget",
        "activation"
      ],
      "type": "string"
    },
    "units": {
      "items": {
        "maxLength": 160,
        "type": "string"
      },
      "maxItems": 512,
      "minItems": 1,
      "type": "array",
      "uniqueItems": true
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_resource_usage

Read measured process CPU/RAM/storage, UID network counters and command executor CPU grouped by actor. Explicitly excludes unmeasurable per-widget battery and WebView CPU attribution. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `resourceUsage`. [Token scope definitions](token-permissions.md#resourceusage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("resourceUsage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_restart

Acknowledge, then recreate the launcher and listeners without killing the process or changing saved configuration. Reconnect and verify a new instanceId through frecency_device_info. safeMode true restarts into safe mode (bundled home page only, mutations blocked except recovery) and needs the explicit launcher.safeMode grant; a plain restart, including leaving safe mode with safeMode false, needs the explicit command.restart grant. Neither is part of launcher.edit.

Ordinary command: `restart`. [Token scope definitions](token-permissions.md#restart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("restart", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `safeMode` | No | `boolean` | `Not declared` | Restart into safe mode. Defaults to false. Entering safe mode needs the launcher.safeMode grant; leaving it needs command.restart. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "safeMode": {
      "description": "Restart into safe mode. Defaults to false. Entering safe mode needs the launcher.safeMode grant; leaving it needs command.restart.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_role_request

Request the HOME role through the system dialog (owner confirms on the phone; result is requested, then verified by re-reading the holder). Only HOME is requestable by Frecency; assistant/sms/browser/dialer require component sets Frecency does not declare and must not declare merely to request roles, so those open the default-apps Settings screen and report settings_opened. Explicit command.roleRequest grant only.

Ordinary command: `roleRequest`. [Token scope definitions](token-permissions.md#rolerequest). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("roleRequest", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `role` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["home", "sms", "browser", "dialer", "assistant"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "role": {
      "enum": [
        "home",
        "sms",
        "browser",
        "dialer",
        "assistant"
      ],
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [
    "role"
  ],
  "type": "object"
}
```

## frecency_roles_list

RoleManager roles relevant to a launcher (home, sms, browser, dialer, assistant) with current holder package, whether Frecency holds/is eligible, and honest unknown where Android restricts holder reads. Explicit command.rolesList grant or apps.read.v4.

Ordinary command: `rolesList`. [Token scope definitions](token-permissions.md#roleslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("rolesList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_screenshot

Capture a bounded PNG of the launcher.

Ordinary command: `screenshot`. [Token scope definitions](token-permissions.md#screenshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("screenshot", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_scroll_by

Scroll the selected page by an exact pixel delta.

Ordinary command: `scrollBy`. [Token scope definitions](token-permissions.md#scrollby). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("scrollBy", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `deltaY` | Yes | `integer` | `Not declared` | Vertical pixel delta. Positive moves down. {"maximum": 10000, "minimum": -10000} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "deltaY": {
      "description": "Vertical pixel delta. Positive moves down.",
      "maximum": 10000,
      "minimum": -10000,
      "type": "integer"
    }
  },
  "required": [
    "deltaY"
  ],
  "type": "object"
}
```

## frecency_scroll_to

Scroll the selected page to a semantic ID.

Ordinary command: `scrollTo`. [Token scope definitions](token-permissions.md#scrollto). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("scrollTo", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from frecency_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "semanticId": {
      "description": "Stable Frecency semantic ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "semanticId"
  ],
  "type": "object"
}
```

## frecency_search_collections

List local search collections and document counts. docs and tools are protected, rebuilt from the installed APK. Other collections contain only explicitly indexed owner content.

Ordinary command: `searchCollections`. [Token scope definitions](token-permissions.md#searchcollections). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchCollections", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `5` | See the complete schema below. {"maximum": 20, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 10000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "default": 5,
      "maximum": 20,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 10000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_search_index

Atomically upsert, remove or clear owner search documents. Reserved docs/tools collections cannot be changed. Upsert replaces IDs and accepts at most 32 documents with id, title, text and optional aliases/uri. Remove requires ids; clear removes one collection. Search indexes do not crawl files or private data. Maximum 2000 documents per custom collection, 10000 overall. Mutations are unavailable in read-only mode.

Ordinary command: `searchIndex`. [Token scope definitions](token-permissions.md#searchindex). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchIndex", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["upsert", "remove", "clear"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `collection` | Yes | `string` | `Not declared` | Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text. {"maxLength": 64, "pattern": "^[a-z][a-z0-9_.-]{0,63}$"} |
| `documents` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 32, "minItems": 1} |
| `ids` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 32, "minItems": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "upsert",
        "remove",
        "clear"
      ],
      "maxLength": 16,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "collection": {
      "description": "Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text.",
      "maxLength": 64,
      "pattern": "^[a-z][a-z0-9_.-]{0,63}$",
      "type": "string"
    },
    "documents": {
      "items": {
        "additionalProperties": false,
        "properties": {
          "aliases": {
            "description": "Optional synonyms and alternative task descriptions.",
            "maxLength": 8192,
            "type": "string"
          },
          "id": {
            "description": "Exact opaque document ID. It is a database key, never a file path.",
            "maxLength": 256,
            "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$",
            "type": "string"
          },
          "text": {
            "description": "Nonempty searchable document text.",
            "maxLength": 32768,
            "minLength": 1,
            "type": "string"
          },
          "title": {
            "description": "Human-readable document title.",
            "maxLength": 512,
            "minLength": 1,
            "type": "string"
          },
          "uri": {
            "description": "Optional source reference, never fetched automatically.",
            "maxLength": 1024,
            "type": "string"
          }
        },
        "required": [
          "id",
          "title",
          "text"
        ],
        "type": "object"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array"
    },
    "ids": {
      "items": {
        "description": "Exact opaque document ID. It is a database key, never a file path.",
        "maxLength": 256,
        "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$",
        "type": "string"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array"
    }
  },
  "required": [
    "collection",
    "action"
  ],
  "type": "object"
}
```

## frecency_search_provider_execute

Execute one result by providerId and actionId from frecency_search_providers_query; pass the same query for the web provider. Revalidated at fire time (provider still enabled, custom action still defined, app still installed and not hidden). File results are informational and return unsupported. Outcomes are honest: launched, requested, unsupported, unavailable or permission_required, never a claimed success that did not happen. Explicit command.searchProviderExecute grant only.

Ordinary command: `searchProviderExecute`. [Token scope definitions](token-permissions.md#searchproviderexecute). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchProviderExecute", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `actionId` | Yes | `string` | `Not declared` | Action id from the query result. {"maxLength": 512} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `providerId` | Yes | `string` | `Not declared` | Provider id from the query result. {"maxLength": 80} |
| `query` | No | `string` | `Not declared` | Original query; required for the web provider. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "actionId": {
      "description": "Action id from the query result.",
      "maxLength": 512,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "providerId": {
      "description": "Provider id from the query result.",
      "maxLength": 80,
      "type": "string"
    },
    "query": {
      "description": "Original query; required for the web provider.",
      "maxLength": 128,
      "type": "string"
    }
  },
  "required": [
    "providerId",
    "actionId"
  ],
  "type": "object"
}
```

## frecency_search_providers_get

Read the ordered search provider registry (apps, contacts, files, web, settings, actions) with enabled state, privacy class (localOnly, localOnlySensitive, queryLeavesDeviceOnExecute), availability and reason, plus custom action titles/aliases. File roots and the web template are private state: bundle holders see counts/redaction only; owner and explicit command.searchProvidersGet holders see values. Custom action intent payloads are never returned. Contacts/files are disabled by default; contacts is unavailable in the hardened build (no contacts permission declared). Needs explicit command.searchProvidersGet, launcher.read.v4 or launcher.edit.v5.

Ordinary command: `searchProvidersGet`. [Token scope definitions](token-permissions.md#searchprovidersget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchProvidersGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_search_providers_query

Run one query across enabled providers and return ranked results (exact title, prefix, alias, substring, subtitle, web last; frecency score and provider order break ties within a tier). Search grammar: scope prefixes a:/g:/s:/>/c:/f:/e:/? narrow kinds (e: calendar events; calendar provider is opt-in via searchProvidersUpdate and needs calendar enrolment + READ_CALENDAR + calendar.read authority; contacts rows include call/message actions resolved at execute; files include MediaStore rows only under explicit file roots; matching is transliteration/pinyin/typo tolerant; provider order is query-class conditional when enabled, tier still dominates; saved searches and smart groups appear as Actions rows) (n: notifications parses but reports unavailable, deferred for privacy), -exclude, exact-phrase quotes, in:group and tag:name filter; app shortcuts appear as Actions results (shortcut:<package>/<id>) and settings match by fuzzy index plus synonyms. Results carry providerId, providerKind, actionId, title, subtitle, tier and score only; custom intent payloads are never returned and custom-action subtitles name the destination scheme class only (the owner drawer names the exact destination, so a spoofed title cannot present as an app or Settings result). Contacts/files providers are skipped with grant_required unless the caller also holds contacts/files authority. The web provider matches locally; the query leaves the device only on execute. Explicit command.searchProvidersQuery grant only; no bundle includes it.

Ordinary command: `searchProvidersQuery`. [Token scope definitions](token-permissions.md#searchprovidersquery). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchProvidersQuery", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `Not declared` | Maximum results, 1 to 100. Defaults to 30. {"maximum": 100, "minimum": 1} |
| `query` | Yes | `string` | `Not declared` | Search query, at most 128 characters. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "description": "Maximum results, 1 to 100. Defaults to 30.",
      "maximum": 100,
      "minimum": 1,
      "type": "integer"
    },
    "query": {
      "description": "Search query, at most 128 characters.",
      "maxLength": 128,
      "type": "string"
    }
  },
  "required": [
    "query"
  ],
  "type": "object"
}
```

## frecency_search_providers_update

Validated partial update: patch {providers?[{id,kind,enabled,title}], customActions?[{id,title,aliases,intentAction,data}] or null, fileRoots?[absolute paths], webSearchUrlTemplate? (https URL containing {query}, plain host, no userinfo)}. Custom actions, file roots and the web template are private security-policy state, never written to the public config document; writing them needs the owner or explicit command.searchProvidersUpdate plus command.searchProviderExecute (launcher.edit.v5 edits provider enable/order only). Custom actions are a closed allowlist: VIEW with https/http/geo/market data, DIAL with tel data, SENDTO with mailto/sms/smsto data; data is required and shape-checked, no component or extras, no direct-call/settings/share actions. File roots are canonicalized and app-private/system roots are rejected. Optional expectedConfigRevision CAS. Journaled for undo (config part). Blocked in safe mode. Needs explicit command.searchProvidersUpdate or launcher.edit.v5.

Ordinary command: `searchProvidersUpdate`. [Token scope definitions](token-permissions.md#searchprovidersupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchProvidersUpdate", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `patch` | Yes | `object` | `Not declared` | Patch object: providers, customActions, fileRoots, webSearchUrlTemplate. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "maxLength": 80,
      "type": "string"
    },
    "patch": {
      "description": "Patch object: providers, customActions, fileRoots, webSearchUrlTemplate.",
      "type": "object"
    }
  },
  "required": [
    "patch"
  ],
  "type": "object"
}
```

## frecency_search_query

Search offline collections with weighted BM25, exact identifier boosts, prefixes, authored aliases and bounded typo correction. No model or network. collection defaults to docs; tools returns current input schemas permitted by trusted turn access; files searches the metadata-only file index (files.read.v2, name/path/size/mtime, never contents). Results include excerpts and IDs for searchRead. Plain text only, no SQL or FTS operators. Follow total/hasMore with limit and offset.

Ordinary command: `searchQuery`. [Token scope definitions](token-permissions.md#searchquery). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchQuery", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `collection` | No | `string` | `"docs"` | Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text. {"maxLength": 64, "pattern": "^[a-z][a-z0-9_.-]{0,63}$"} |
| `fuzzy` | No | `boolean` | `true` | See the complete schema below. |
| `limit` | No | `integer` | `5` | See the complete schema below. {"maximum": 20, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 10000, "minimum": 0} |
| `query` | Yes | `string` | `Not declared` | Plain text task, identifier or keywords, up to 16 normalized terms. {"maxLength": 512, "minLength": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "collection": {
      "default": "docs",
      "description": "Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text.",
      "maxLength": 64,
      "pattern": "^[a-z][a-z0-9_.-]{0,63}$",
      "type": "string"
    },
    "fuzzy": {
      "default": true,
      "type": "boolean"
    },
    "limit": {
      "default": 5,
      "maximum": 20,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 10000,
      "minimum": 0,
      "type": "integer"
    },
    "query": {
      "description": "Plain text task, identifier or keywords, up to 16 normalized terms.",
      "maxLength": 512,
      "minLength": 1,
      "type": "string"
    }
  },
  "required": [
    "query"
  ],
  "type": "object"
}
```

## frecency_search_read

Read the full text of one exact search result ID in a collection. docs is the default. tools returns a live contract only when permitted by trusted turn access. Never reads paths or external URLs.

Ordinary command: `searchRead`. [Token scope definitions](token-permissions.md#searchread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("searchRead", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `collection` | No | `string` | `"docs"` | Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text. {"maxLength": 64, "pattern": "^[a-z][a-z0-9_.-]{0,63}$"} |
| `id` | Yes | `string` | `Not declared` | Exact opaque document ID. It is a database key, never a file path. {"maxLength": 256, "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$"} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "collection": {
      "default": "docs",
      "description": "Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text.",
      "maxLength": 64,
      "pattern": "^[a-z][a-z0-9_.-]{0,63}$",
      "type": "string"
    },
    "id": {
      "description": "Exact opaque document ID. It is a database key, never a file path.",
      "maxLength": 256,
      "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$",
      "type": "string"
    }
  },
  "required": [
    "id"
  ],
  "type": "object"
}
```

## frecency_select_page

Select one page by its stable ID.

Ordinary command: `selectPage`. [Token scope definitions](token-permissions.md#selectpage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("selectPage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `pageId` | Yes | `string` | `Not declared` | Stable Frecency page ID from frecency_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "pageId": {
      "description": "Stable Frecency page ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "pageId"
  ],
  "type": "object"
}
```

## frecency_sequence

Execute 1 to 64 allowlisted steps locally on the phone in one round trip, each step {type, request, delayMs?} with delayMs 0..10000 before that step (total delay capped at 60000). Inner types: selectPage, tap, longPress, setText, scrollBy, scrollTo, launchApp, appAction launch/appInfo, pageManage, widgetManage, addWidget, gridSet, widgetMove, widgetResize, themeApply, layoutApply, accessibilityAction, accessibilityGlobalAction, accessibilityGesture, notificationManage. Every step is grant/policy pre-checked under your actor before the first executes, then dispatched through the full pipeline with its own execution identity. Stops at the first failure unless continueOnError is true. Closed loop (0.60): each action ack includes foregroundPackage observed after the step; verify/waitFor steps {type:verify|waitFor, request:{expectPackage?, expectScreen?, expectPageId?, expectText?, expectTextAbsent?, expectContentDescription?, expectViewId?, expectWindowClass?, expectNodeCountAtLeast?, expectShadeOpen?, expectKeyboardVisible?, timeoutMs? 0..30000 default 3000, captureScreenshot?}} poll actual state (tree predicates on visible nodes, shade/keyboard from window list; unavailable evidence never passes) and fail the sequence at that index with expected vs actual plus a capped accessibility-tree capture (failure only, never on success; screenshot is launcher-window-only so captureScreenshot reports unavailable with the tree summary). Returns one compact result with a slim ack per step. Needs explicit command.sequence plus each inner command grant; no bundle includes it.

Ordinary command: `sequence`. [Token scope definitions](token-permissions.md#sequence). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("sequence", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `continueOnError` | No | `boolean` | `Not declared` | Continue past a failed step. Defaults to false. |
| `steps` | Yes | `array` | `Not declared` | Step objects: {type, request, delayMs?}. {"maxItems": 64, "minItems": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "continueOnError": {
      "description": "Continue past a failed step. Defaults to false.",
      "type": "boolean"
    },
    "steps": {
      "description": "Step objects: {type, request, delayMs?}.",
      "items": {
        "type": "object"
      },
      "maxItems": 64,
      "minItems": 1,
      "type": "array"
    }
  },
  "required": [
    "steps"
  ],
  "type": "object"
}
```

## frecency_set_text

Set an editable text input or text widget by semantic ID.

Ordinary command: `setText`. [Token scope definitions](token-permissions.md#settext). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("setText", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from frecency_snapshot. {"maxLength": 256} |
| `text` | Yes | `string` | `Not declared` | New editable input or text widget value. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "semanticId": {
      "description": "Stable Frecency semantic ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    },
    "text": {
      "description": "New editable input or text widget value.",
      "maxLength": 8192,
      "type": "string"
    }
  },
  "required": [
    "semanticId",
    "text"
  ],
  "type": "object"
}
```

## frecency_share_inbox_list

List pending received shares (owner-only): metadata, text digest and, for the owner, bounded text. Streams stay in private storage until forwarded or discarded; expiry is 24 h.

Ordinary command: `shareInboxList`. [Token scope definitions](token-permissions.md#shareinboxlist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shareInboxList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_share_inbox_manage

Forward a received share to an allowlisted destination, save it as a searchable note, or discard it (owner-only). Forwarding re-shares Frecency's own copy; the sender's URI grant is never forwarded. Streams are never auto-forwarded.

Ordinary command: `shareInboxManage`. [Token scope definitions](token-permissions.md#shareinboxmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shareInboxManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["forward", "discard", "saveNote"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `destinationId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "forward",
        "discard",
        "saveNote"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "destinationId": {
      "maxLength": 64,
      "type": "string"
    },
    "id": {
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [
    "id",
    "action"
  ],
  "type": "object"
}
```

## frecency_share_send

Send text and/or files through ACTION_SEND/SEND_MULTIPLE to an allowlisted destination, the system chooser, or (owner only) an explicit package/component. Scoped callers must use a destinationId from the private allowlist or the chooser; explicit targets are owner-only, so a scoped grant cannot exfiltrate to an arbitrary app. URIs must be content:// or a /sdcard path; files are copied to Frecency's own outbox and re-shared under its FileProvider with a read grant — private filesDir paths are refused and sender grants are never forwarded. Requires the share bridge enabled. Explicit command.shareSend grant only.

Ordinary command: `shareSend`. [Token scope definitions](token-permissions.md#sharesend). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shareSend", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `chooserTitle` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 120} |
| `destinationId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `mimeType` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `subject` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 512} |
| `targetComponent` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 512} |
| `targetPackage` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `text` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 16384} |
| `uris` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 8} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "chooserTitle": {
      "maxLength": 120,
      "type": "string"
    },
    "destinationId": {
      "maxLength": 64,
      "type": "string"
    },
    "mimeType": {
      "maxLength": 128,
      "type": "string"
    },
    "subject": {
      "maxLength": 512,
      "type": "string"
    },
    "targetComponent": {
      "maxLength": 512,
      "type": "string"
    },
    "targetPackage": {
      "maxLength": 255,
      "type": "string"
    },
    "text": {
      "maxLength": 16384,
      "type": "string"
    },
    "uris": {
      "items": {
        "maxLength": 2048,
        "type": "string"
      },
      "maxItems": 8,
      "type": "array"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_shell

Run a shell command. backend selects the identity: app (launcher user), root (su), or shizuku (ADB shell uid 2000 via the owner-gated Shizuku bridge; refused when the bridge is disabled, not running, ungranted, or root-mode). Without backend, root=true means su and root absent/false means the app user. Shizuku runs are capped at 120s and 256KiB output and refuse plainly destructive package/device commands.

Ordinary command: `shell`. [Token scope definitions](token-permissions.md#shell). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shell", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `backend` | No | `string` | `Not declared` | Shell identity: app, root or shizuku (ADB shell uid 2000, owner-gated bridge). {"maxLength": 16} |
| `command` | Yes | `string` | `Not declared` | Command run by Frecency. Root is requested by default. {"maxLength": 8192} |
| `maxOutputBytes` | No | `integer` | `65536` | Maximum combined stdout and stderr bytes. Defaults to 65536; maximum 1048576. {"maximum": 1048576, "minimum": 1} |
| `root` | No | `boolean` | `Not declared` | Legacy spelling: true runs through su, false/absent runs as the launcher app user. Prefer backend; a root value contradicting backend is rejected. |
| `timeoutMilliseconds` | No | `integer` | `30000` | Command timeout in milliseconds. Defaults to 30000. {"maximum": 2147483647, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "backend": {
      "description": "Shell identity: app, root or shizuku (ADB shell uid 2000, owner-gated bridge).",
      "maxLength": 16,
      "type": "string"
    },
    "command": {
      "description": "Command run by Frecency. Root is requested by default.",
      "maxLength": 8192,
      "type": "string"
    },
    "maxOutputBytes": {
      "default": 65536,
      "description": "Maximum combined stdout and stderr bytes. Defaults to 65536; maximum 1048576.",
      "maximum": 1048576,
      "minimum": 1,
      "type": "integer"
    },
    "root": {
      "description": "Legacy spelling: true runs through su, false/absent runs as the launcher app user. Prefer backend; a root value contradicting backend is rejected.",
      "type": "boolean"
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "description": "Command timeout in milliseconds. Defaults to 30000.",
      "maximum": 2147483647,
      "minimum": 1,
      "type": "integer"
    }
  },
  "required": [
    "command"
  ],
  "type": "object"
}
```

## frecency_shell_session_forget

Remove one terminal shell session and its retained output. Refuses active sessions; stop and observe completion first.

Ordinary command: `shellSessionForget`. [Token scope definitions](token-permissions.md#shellsessionforget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shellSessionForget", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "streamId": {
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "streamId"
  ],
  "type": "object"
}
```

## frecency_shell_session_read

Read retained shell events from an integer cursor. Follow nextCursor/hasMore; historyGap/lostEvents exposes overwritten history. Optional waitMilliseconds long-polls for an event or completion. Pages also respect the shared response-byte budget.

Ordinary command: `shellSessionRead`. [Token scope definitions](token-permissions.md#shellsessionread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shellSessionRead", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `cursor` | No | `integer` | `0` | See the complete schema below. {"maximum": 9223372036854775807, "minimum": 0} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `waitMilliseconds` | No | `integer` | `0` | See the complete schema below. {"maximum": 30000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "cursor": {
      "default": 0,
      "maximum": 9223372036854775807,
      "minimum": 0,
      "type": "integer"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "streamId": {
      "maxLength": 36,
      "type": "string"
    },
    "waitMilliseconds": {
      "default": 0,
      "maximum": 30000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [
    "streamId"
  ],
  "type": "object"
}
```

## frecency_shell_session_start

Start a process-owned shell session using the existing shell-stream runner. Read incremental events from any ordinary binding, including HTML widgets, after transport disconnects. root defaults false (app sandbox); set true only for explicit root. Output history is bounded and gaps are explicit. Sessions end with the app process.

Ordinary command: `shellSessionStart`. [Token scope definitions](token-permissions.md#shellsessionstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shellSessionStart", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `bufferBytes` | No | `integer` | `1048576` | See the complete schema below. {"maximum": 8388608, "minimum": 65536} |
| `chunkBytes` | No | `integer` | `4096` | See the complete schema below. {"maximum": 65536, "minimum": 1} |
| `command` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 8192} |
| `maximumEvents` | No | `integer` | `1024` | See the complete schema below. {"maximum": 4096, "minimum": 1} |
| `retentionMinutes` | No | `integer` | `60` | See the complete schema below. {"maximum": 1440, "minimum": 1} |
| `root` | No | `boolean` | `false` | See the complete schema below. |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"maximum": 2147483647, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "bufferBytes": {
      "default": 1048576,
      "maximum": 8388608,
      "minimum": 65536,
      "type": "integer"
    },
    "chunkBytes": {
      "default": 4096,
      "maximum": 65536,
      "minimum": 1,
      "type": "integer"
    },
    "command": {
      "maxLength": 8192,
      "type": "string"
    },
    "maximumEvents": {
      "default": 1024,
      "maximum": 4096,
      "minimum": 1,
      "type": "integer"
    },
    "retentionMinutes": {
      "default": 60,
      "maximum": 1440,
      "minimum": 1,
      "type": "integer"
    },
    "root": {
      "default": false,
      "type": "boolean"
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 2147483647,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [
    "command"
  ],
  "type": "object"
}
```

## frecency_shell_session_stop

Request cancellation of one process-owned shell session. Read until active=false and inspect the terminal event. Cancellation does not roll back side effects.

Ordinary command: `shellSessionStop`. [Token scope definitions](token-permissions.md#shellsessionstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shellSessionStop", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "streamId": {
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "streamId"
  ],
  "type": "object"
}
```

## frecency_shell_sessions_list

List process-owned active and retained terminal shell sessions, newest first, without output contents.

Ordinary command: `shellSessionsList`. [Token scope definitions](token-permissions.md#shellsessionslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shellSessionsList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_shell_stream

Stream command output through SSE log notifications. Opt in with params._meta io.modelcontextprotocol/logLevel=info. timeoutMilliseconds=0 runs until cancellation. Root defaults to true; set false for app permissions.

Ordinary command: `shellStream`. [Token scope definitions](token-permissions.md#shellstream). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shellStream", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `chunkBytes` | No | `integer` | `4096` | Maximum bytes per output chunk. Output is base64 encoded without a total output limit. {"maximum": 65536, "minimum": 1} |
| `command` | Yes | `string` | `Not declared` | Command run by Frecency. Root is requested by default. {"maxLength": 8192} |
| `root` | No | `boolean` | `Not declared` | Legacy spelling: true runs through su, false/absent runs as the launcher app user. Prefer backend; a root value contradicting backend is rejected. |
| `timeoutMilliseconds` | No | `integer` | `0` | Deadline in milliseconds. Zero, the default, keeps streaming until stopped or disconnected. {"maximum": 2147483647, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "chunkBytes": {
      "default": 4096,
      "description": "Maximum bytes per output chunk. Output is base64 encoded without a total output limit.",
      "maximum": 65536,
      "minimum": 1,
      "type": "integer"
    },
    "command": {
      "description": "Command run by Frecency. Root is requested by default.",
      "maxLength": 8192,
      "type": "string"
    },
    "root": {
      "description": "Legacy spelling: true runs through su, false/absent runs as the launcher app user. Prefer backend; a root value contradicting backend is rejected.",
      "type": "boolean"
    },
    "timeoutMilliseconds": {
      "default": 0,
      "description": "Deadline in milliseconds. Zero, the default, keeps streaming until stopped or disconnected.",
      "maximum": 2147483647,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [
    "command"
  ],
  "type": "object"
}
```

## frecency_shell_stream_stop

Stop a stream owned by the same MCP session.

Ordinary command: `shellStreamStop`. [Token scope definitions](token-permissions.md#shellstreamstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shellStreamStop", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `streamId` | Yes | `string` | `Not declared` | Stream UUID from the started notification. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "streamId": {
      "description": "Stream UUID from the started notification.",
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "streamId"
  ],
  "type": "object"
}
```

## frecency_shortcut_launch

Launch one app shortcut via LauncherApps.startShortcut, re-checking shortcut-host permission and hidden authority at launch time. Explicit command.shortcutLaunch grant or apps.launch.v2.

Ordinary command: `shortcutLaunch`. [Token scope definitions](token-permissions.md#shortcutlaunch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shortcutLaunch", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `shortcutId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "packageName": {
      "maxLength": 255,
      "type": "string"
    },
    "shortcutId": {
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "packageName",
    "shortcutId"
  ],
  "type": "object"
}
```

## frecency_shortcut_pin

Pin or unpin one app shortcut for this launcher via LauncherApps.pinShortcuts (shortcut-host permission required). Pinned state is Android state; the catalogue reports it. placeTile=true (with pinned=true) also places a pinned-shortcut home tile on the selected page (deduped; first free cell) that launches the shortcut, falling back to the app with a toast if it disappears. Explicit command.shortcutPin grant only.

Ordinary command: `shortcutPin`. [Token scope definitions](token-permissions.md#shortcutpin). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("shortcutPin", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `pinned` | No | `boolean` | `true` | See the complete schema below. |
| `placeTile` | No | `boolean` | `false` | See the complete schema below. |
| `shortcutId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "packageName": {
      "maxLength": 255,
      "type": "string"
    },
    "pinned": {
      "default": true,
      "type": "boolean"
    },
    "placeTile": {
      "default": false,
      "type": "boolean"
    },
    "shortcutId": {
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "packageName",
    "shortcutId"
  ],
  "type": "object"
}
```

## frecency_snapshot

Read the current semantic launcher UI tree.

Ordinary command: `snapshot`. [Token scope definitions](token-permissions.md#snapshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("snapshot", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_state_diff

Diff two of your state snapshots (fromId/toId) or two client-supplied documents (from/to, each capped at 256 KiB). Stored snapshots are re-filtered under your current authority before diffing; without hidden authority, aggregate apps/notifications counts in stored snapshots null out when a hide list applies (truncated per-package detail cannot subtract a hidden package exactly). Output is capped and reports truncated plus per-cap counts. Explicit command.stateDiff grant only.

Ordinary command: `stateDiff`. [Token scope definitions](token-permissions.md#statediff). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("stateDiff", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `from` | No | `object` | `Not declared` | See the complete schema below. |
| `fromId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `to` | No | `object` | `Not declared` | See the complete schema below. |
| `toId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "from": {
      "type": "object"
    },
    "fromId": {
      "maxLength": 36,
      "type": "string"
    },
    "to": {
      "type": "object"
    },
    "toId": {
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_state_snapshot

Capture a bounded, actor-bound state snapshot (device, launcher, foreground, notifications counts, apps) filtered by the caller's authority at capture time and re-filtered on read. Returns snapshotId and the captured sections; pass baselineId to also diff against an earlier snapshot of yours. Stored privately, capped and expiring. Explicit command.stateSnapshot grant only.

Ordinary command: `stateSnapshot`. [Token scope definitions](token-permissions.md#statesnapshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("stateSnapshot", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `baselineId` | No | `string` | `Not declared` | Earlier snapshotId of yours to diff against. {"maxLength": 36} |
| `sections` | No | `array` | `Not declared` | Subset of device, launcher, foreground, notifications, apps. {"maxItems": 5} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "baselineId": {
      "description": "Earlier snapshotId of yours to diff against.",
      "maxLength": 36,
      "type": "string"
    },
    "sections": {
      "description": "Subset of device, launcher, foreground, notifications, apps.",
      "items": {
        "maxLength": 32,
        "type": "string"
      },
      "maxItems": 5,
      "type": "array",
      "uniqueItems": true
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_tap

Tap one actionable semantic ID.

Ordinary command: `tap`. [Token scope definitions](token-permissions.md#tap). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("tap", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from frecency_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "semanticId": {
      "description": "Stable Frecency semantic ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "semanticId"
  ],
  "type": "object"
}
```

## frecency_tasker_delete

Delete one prefix-named Tasker task/profile via the vendored proxy. Same gates and explicit command.taskerDelete grant as taskerPut. Snapshot-before-delete and diff checks apply; deleting a task that a profile references as entry/exit refuses rather than leaving a dangling reference. dryRun returns the diff without applying. persisted=false always (see taskerPut).

Ordinary command: `taskerDelete`. [Token scope definitions](token-permissions.md#taskerdelete). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerDelete", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `dryRun` | No | `boolean` | `false` | See the complete schema below. |
| `entityName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |
| `kind` | Yes | `string` | `Not declared` | task or profile. {"maxLength": 16} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "dryRun": {
      "default": false,
      "type": "boolean"
    },
    "entityName": {
      "maxLength": 256,
      "type": "string"
    },
    "kind": {
      "description": "task or profile.",
      "maxLength": 16,
      "type": "string"
    }
  },
  "required": [
    "kind",
    "entityName"
  ],
  "type": "object"
}
```

## frecency_tasker_export

Snapshot the full Tasker configuration (token redacted) to a private Frecency file via the vendored proxy; returns path, sha256, byte count and entity counts, never inline XML. Keeps the last 10 exports. Requires the phone-only Tasker gate on and a paired token. Explicit command.taskerExport grant only; no bundle. Shared-storage backup file handling as in taskerList.

Ordinary command: `taskerExport`. [Token scope definitions](token-permissions.md#taskerexport). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerExport", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_tasker_get

Read one Tasker entity (project/profile/task/scene by exact name or id) as XML via the vendored proxy, size-capped inline (default 256 KiB, max 1 MiB; over-cap returns summary only, use taskerExport). The proxy token is redacted from returned XML. Requires the phone-only Tasker gate on and a paired token. Explicit command.taskerGet grant only; no bundle. Shared-storage backup file handling as in taskerList.

Ordinary command: `taskerGet`. [Token scope definitions](token-permissions.md#taskerget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `entityId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 32} |
| `entityName` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |
| `includeXml` | No | `boolean` | `true` | See the complete schema below. |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["project", "profile", "task", "scene"], "maxLength": 64} |
| `maxXmlBytes` | No | `integer` | `262144` | See the complete schema below. {"maximum": 1048576, "minimum": 1024} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "entityId": {
      "maxLength": 32,
      "type": "string"
    },
    "entityName": {
      "maxLength": 256,
      "type": "string"
    },
    "includeXml": {
      "default": true,
      "type": "boolean"
    },
    "kind": {
      "enum": [
        "project",
        "profile",
        "task",
        "scene"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "maxXmlBytes": {
      "default": 262144,
      "maximum": 1048576,
      "minimum": 1024,
      "type": "integer"
    }
  },
  "required": [
    "kind"
  ],
  "type": "object"
}
```

## frecency_tasker_import

Replace the whole Tasker configuration with the supplied TaskerData XML. Destructive beyond the write prefix by design: requires the Tasker gate, the separate phone-only write gate (default off), a paired token and the explicit command.taskerImport grant (no bundle). A snapshot of the current config is always taken first and kept; dryRun=true returns the added/changed/removed diff plus the snapshot sha256, and a real import requires confirmSnapshotSha256 equal to the fresh pre-import snapshot sha, so a config that changed since review refuses. Anonymous tasks/profiles/scenes and duplicate names/ids refuse. The proxy token global is preserved across the import. persisted=false always (see taskerPut); verified by re-reading after applying.

Ordinary command: `taskerImport`. [Token scope definitions](token-permissions.md#taskerimport). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerImport", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `confirmSnapshotSha256` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `dryRun` | No | `boolean` | `false` | See the complete schema below. |
| `xml` | Yes | `string` | `Not declared` | Whole TaskerData configuration XML. {"maxLength": 4194304} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "confirmSnapshotSha256": {
      "maxLength": 64,
      "type": "string"
    },
    "dryRun": {
      "default": false,
      "type": "boolean"
    },
    "xml": {
      "description": "Whole TaskerData configuration XML.",
      "maxLength": 4194304,
      "type": "string"
    }
  },
  "required": [
    "xml"
  ],
  "type": "object"
}
```

## frecency_tasker_list

List Tasker projects/profiles/tasks/scenes (kind, id, name) and global variable names (names only, never values) via the vendored proxy on 127.0.0.1:1821. Requires the phone-only Tasker gate on and a paired proxy token; gate off refuses before any socket. Explicit command.taskerList grant only; no bundle. Each read makes Tasker write its full configuration to shared storage (/sdcard/Tasker/configs/user/tasker-mcp-live.xml); Frecency attempts to delete it after reading and reports sharedBackupFile honestly.

Ordinary command: `taskerList`. [Token scope definitions](token-permissions.md#taskerlist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `kind` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["project", "profile", "task", "scene"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "kind": {
      "enum": [
        "project",
        "profile",
        "task",
        "scene"
      ],
      "maxLength": 64,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_tasker_put

Create or replace one Tasker task/profile (entity XML, optionally wrapped in a single-entity TaskerData export) via the vendored proxy. The entity name must carry the phone-configured write-allow prefix (default MCP_; empty prefix disables writes). Requires the Tasker gate on, the separate phone-only write gate on (default off), a paired token and the explicit command.taskerPut grant (no bundle). A snapshot of the current config is kept before writing; the fresh-vs-proposed diff must touch only the target (plus project membership) or the write refuses. dryRun returns the diff without applying. Result always carries persisted=false: edits live in Tasker's running copy and vanish on Tasker restart unless saved in the Tasker editor. Tasks apply via Import Data in place by name (Tasker's own refusal surfaces as tasker_import_failed); profiles apply as a whole-config import. Verified by re-reading the config after applying; applied_unverified is reported honestly with verifyDetail naming whether readbacks showed the change, never as success.

Ordinary command: `taskerPut`. [Token scope definitions](token-permissions.md#taskerput). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerPut", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `dryRun` | No | `boolean` | `false` | See the complete schema below. |
| `kind` | Yes | `string` | `Not declared` | task or profile. {"maxLength": 16} |
| `xml` | Yes | `string` | `Not declared` | Single Task/Profile entity XML. {"maxLength": 1048576} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "dryRun": {
      "default": false,
      "type": "boolean"
    },
    "kind": {
      "description": "task or profile.",
      "maxLength": 16,
      "type": "string"
    },
    "xml": {
      "description": "Single Task/Profile entity XML.",
      "maxLength": 1048576,
      "type": "string"
    }
  },
  "required": [
    "kind",
    "xml"
  ],
  "type": "object"
}
```

## frecency_tasker_run

Run any named Tasker task via Tasker's external-access broadcast (general bridge, 0.98.0: no per-task allowlist). Tasker tasks are arbitrary automation: explicit command.taskerRun grant only, no bundle, and the phone-only Tasker gate (Bridges settings or the Tasker chrome switch) must be on. Variables are bounded lowercase local variables with string/number/boolean values, sent as Tasker %name values; parameters map to %par1..%par8. Outcome is submitted, never delivered or completed: Tasker completion broadcasts are unauthenticated and are not trusted. Audit records the task name and variable names, never values.

Ordinary command: `taskerRun`. [Token scope definitions](token-permissions.md#taskerrun). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerRun", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `parameters` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 8} |
| `priority` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 10, "minimum": 0} |
| `taskName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `variables` | No | `object` | `Not declared` | Lowercase local variable name to string, number or boolean value, at most 16. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "parameters": {
      "items": {
        "maxLength": 1024,
        "type": "string"
      },
      "maxItems": 8,
      "type": "array"
    },
    "priority": {
      "maximum": 10,
      "minimum": 0,
      "type": "integer"
    },
    "taskName": {
      "maxLength": 128,
      "type": "string"
    },
    "variables": {
      "description": "Lowercase local variable name to string, number or boolean value, at most 16.",
      "type": "object"
    }
  },
  "required": [
    "taskName"
  ],
  "type": "object"
}
```

## frecency_tasker_status

Tasker bridge posture, read-only: installed, package, version, run-tasks permission granted, phone-only gate enabled, externalAccess (always unknown: Tasker's Allow External Access setting cannot be read and is never probed with a real task), proxy state (not_configured/down/up/unauthorized, cached authenticated ping to 127.0.0.1:1821, project version vs the vendored asset), config-write posture (separate phone-only write gate default off, write-allow prefix, last write with persisted=false), inbound (removed in 0.98.0) and the last run outcome (task and variable names only). Callable with the gate off so the gate state itself is reportable. Explicit command.taskerStatus grant only; no bundle.

Ordinary command: `taskerStatus`. [Token scope definitions](token-permissions.md#taskerstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("taskerStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_termux_run

Run an argv-only command in Termux via the RUN_COMMAND intent. This is arbitrary code execution as the Termux user: explicit command.termuxRun grant only, no bundle, denied to widgets. path must be absolute under an allowlisted root (default Termux home/prefix); no shell form, no environment map, workdir under allowlisted roots. Requires the bridge enabled on the phone, the com.termux.permission.RUN_COMMAND permission granted, and Termux allow-external-apps=true. The Google Play Termux build lacks the RUN_COMMAND API entirely and fails bridge_target_unavailable before any permission check; install F-Droid/GitHub Termux for this bridge. Results return through a token-bound exactly-once PendingIntent; timeout reports outcome unknown, never success.

Ordinary command: `termuxRun`. [Token scope definitions](token-permissions.md#termuxrun). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("termuxRun", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `args` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `background` | No | `boolean` | `true` | See the complete schema below. |
| `path` | Yes | `string` | `Not declared` | Absolute executable/script path under an allowlisted root. {"maxLength": 1024} |
| `sessionAction` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["switchToNewSessionAndOpenActivity", "keepCurrentSessionAndOpenActivity", "switchToNewSessionAndDontOpenActivity", "keepCurrentSessionAndDontOpenActivity"], "maxLength": 64} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"maximum": 120000, "minimum": 1000} |
| `waitForResult` | No | `boolean` | `true` | See the complete schema below. |
| `workdir` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "args": {
      "items": {
        "maxLength": 4096,
        "type": "string"
      },
      "maxItems": 64,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "background": {
      "default": true,
      "type": "boolean"
    },
    "path": {
      "description": "Absolute executable/script path under an allowlisted root.",
      "maxLength": 1024,
      "type": "string"
    },
    "sessionAction": {
      "enum": [
        "switchToNewSessionAndOpenActivity",
        "keepCurrentSessionAndOpenActivity",
        "switchToNewSessionAndDontOpenActivity",
        "keepCurrentSessionAndDontOpenActivity"
      ],
      "maxLength": 64,
      "type": "string"
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "minimum": 1000,
      "type": "integer"
    },
    "waitForResult": {
      "default": true,
      "type": "boolean"
    },
    "workdir": {
      "maxLength": 1024,
      "type": "string"
    }
  },
  "required": [
    "path"
  ],
  "type": "object"
}
```

## frecency_termux_status

Termux bridge posture: installed, version, variant (google_play/run_command/unknown_no_run_command/not_installed), runCommandApiAvailable, runCommandServicePresent, plain detail, RUN_COMMAND permission granted, bridge enabled, allowed roots, recent run registry (metadata only). The Google Play Termux build has no RUN_COMMAND API at all (nothing to grant); only F-Droid/GitHub Termux defines it. allow-external-apps is unverifiable before a run and is reported as such. Explicit command.termuxStatus grant only; no bundle.

Ordinary command: `termuxStatus`. [Token scope definitions](token-permissions.md#termuxstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("termuxStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_theme_apply

Apply a themeId from frecency_launcher_catalogue. Like the native theme picker this clears the launcher background, widget style defaults and per-widget style overrides, except overrides on locked pages and locked widgets are preserved and counted in preservedStyleOverrides. Blocked in safe mode.

Ordinary command: `themeApply`. [Token scope definitions](token-permissions.md#themeapply). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("themeApply", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `themeId` | Yes | `string` | `Not declared` | Theme ID from frecency_launcher_catalogue. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "themeId": {
      "description": "Theme ID from frecency_launcher_catalogue.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "themeId"
  ],
  "type": "object"
}
```

## frecency_token_lifecycle

Token lifecycle completion. action=status lists visible tokens (owner: all; scoped: self and descendants) with expiry state, days to expiry, credential age, rotation due, last used, lineage and dormant suspension. action=pruneExpired revokes expired tokens the caller may administer (optional ids subset) and reports orphaned descendants, which become effectively disabled rather than silently deleted. Rotation itself stays remoteTokens rotate (secret shown once); expiry is enforced at authentication. Explicit per-action grants only.

Ordinary command: `tokenLifecycle`. [Token scope definitions](token-permissions.md#tokenlifecycle). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("tokenLifecycle", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["status", "pruneExpired"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `ids` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 512} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "enum": [
        "status",
        "pruneExpired"
      ],
      "maxLength": 16,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "ids": {
      "items": {
        "maxLength": 16,
        "pattern": "^[a-f0-9]{16}$",
        "type": "string"
      },
      "maxItems": 512,
      "type": "array",
      "uniqueItems": true
    }
  },
  "required": [
    "action"
  ],
  "type": "object"
}
```

## frecency_tsnet_set

Set embedded tsnet node enabled/hostname/tags. Sensitive and owner-only when enrolled; enabling an unenrolled node is phone-only. There is deliberately no auth-key field: enrolment happens on the phone. Status is frecency_tsnet_status (diagnostics.read).

Ordinary command: `tsnetSet`. [Token scope definitions](token-permissions.md#tsnetset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("tsnetSet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `enabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `hostname` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 63} |
| `tags` | No | `string` | `Not declared` | Comma-separated tag:<name> list. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "enabled": {
      "type": "boolean"
    },
    "hostname": {
      "maxLength": 63,
      "type": "string"
    },
    "tags": {
      "description": "Comma-separated tag:<name> list.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_tsnet_status

Embedded tsnet node status: enabled/compiledIn/supportedAbi/enrolled/running, hostname, tags, fqdn, IPs, certDomains, certReady/certError/prewarmState, handshake errors, lastError and lastStartError, runtimeState (IDLE/STARTING/RUNNING/FAILED), consecutiveStartFailures, nextRetryAtElapsedMs (elapsed-realtime retry deadline or null), retryBlocked (non-transient error latched until explicit enable/resume/heal), and a bounded redacted log tail. The auth URL is never returned. diagnostics.read; works in safe mode. healthy requires running and certReady.

Ordinary command: `tsnetStatus`. [Token scope definitions](token-permissions.md#tsnetstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("tsnetStatus", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_ui_dump

Read the current semantic launcher UI tree.

Ordinary command: `uiDump`. [Token scope definitions](token-permissions.md#uidump). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("uiDump", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    }
  },
  "type": "object"
}
```

## frecency_undo_apply

Apply one undo entry. Requires confirm=true and expectedCurrentRevision (mandatory CAS: the structural revision you previewed against). The undo is itself journaled, so it can be undone. Restoring scripts/automation/unknown namespaces requires owner or config authority. Restored units stay inactive unless already pinned. Explicit command.undoApply grant only.

Ordinary command: `undoApply`. [Token scope definitions](token-permissions.md#undoapply). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("undoApply", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `allowWithoutUndo` | No | `boolean` | `false` | See the complete schema below. |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `confirm` | Yes | `boolean` | `false` | See the complete schema below. |
| `expectedCurrentRevision` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `undoId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "allowWithoutUndo": {
      "default": false,
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "confirm": {
      "default": false,
      "type": "boolean"
    },
    "expectedCurrentRevision": {
      "maxLength": 80,
      "type": "string"
    },
    "undoId": {
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "undoId",
    "confirm",
    "expectedCurrentRevision"
  ],
  "type": "object"
}
```

## frecency_undo_list

List undo journal entries (metadata only, never documents). Non-owners see only their own entries; the owner sees all. Includes per-partition evicted counts so lost history is visible. Explicit command.undoList grant only.

Ordinary command: `undoList`. [Token scope definitions](token-permissions.md#undolist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("undoList", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `actor` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 200, "minimum": 1} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"maximum": 1000000, "minimum": 0} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "actor": {
      "maxLength": 80,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "limit": {
      "maximum": 200,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "maximum": 1000000,
      "minimum": 0,
      "type": "integer"
    }
  },
  "required": [],
  "type": "object"
}
```

## frecency_undo_preview

Preview restoring one undo entry: structural config diff from current to the pre-image, appliesCleanly/diverged, and the partial-scope notes (runtime state, provider bindings, assets and activations are not restored). Explicit command.undoPreview grant only.

Ordinary command: `undoPreview`. [Token scope definitions](token-permissions.md#undopreview). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("undoPreview", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `includeSource` | No | `boolean` | `false` | See the complete schema below. |
| `undoId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "includeSource": {
      "default": false,
      "type": "boolean"
    },
    "undoId": {
      "maxLength": 36,
      "type": "string"
    }
  },
  "required": [
    "undoId"
  ],
  "type": "object"
}
```

## frecency_usage_analytics

Aggregate per-package usage over windowDays (default: configured frecency window): launches (derived from activity-resumed events), foregroundMinutes, lastUsedAt, activeDays, firstInstallTime, and trend versus the previous equal window (compareWindowDays defaults to windowDays). One row per package. Totals cover caller-visible packages before the unusedSinceDays filter (entryCount is the filtered count). Aggregates only: no raw usage events, and non-owner callers get day-coarsened lastUsedAt and firstInstallTime. unusedSinceDays keeps only apps not used for at least that many days (never-used included), with last-used known over max(windowDays, unusedSinceDays). Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.usageAnalytics or apps.read.v3.

Ordinary command: `usageAnalytics`. [Token scope definitions](token-permissions.md#usageanalytics). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("usageAnalytics", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `compareWindowDays` | No | `integer` | `Not declared` | Previous comparison window in days, 1 to 90. Defaults to windowDays. {"maximum": 90, "minimum": 1} |
| `includeHidden` | No | `boolean` | `Not declared` | Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"maximum": 512, "minimum": 1} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"maximum": 100000, "minimum": 0} |
| `unusedSinceDays` | No | `integer` | `Not declared` | Keep only apps unused for at least this many days, 1 to 365 (the last-used lookback bound). {"maximum": 365, "minimum": 1} |
| `windowDays` | No | `integer` | `Not declared` | Analytics window in days, 1 to 90. Defaults to the configured frecency window. {"maximum": 90, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "compareWindowDays": {
      "description": "Previous comparison window in days, 1 to 90. Defaults to windowDays.",
      "maximum": 90,
      "minimum": 1,
      "type": "integer"
    },
    "includeHidden": {
      "description": "Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied.",
      "type": "boolean"
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "minimum": 1,
      "type": "integer"
    },
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "minimum": 0,
      "type": "integer"
    },
    "unusedSinceDays": {
      "description": "Keep only apps unused for at least this many days, 1 to 365 (the last-used lookback bound).",
      "maximum": 365,
      "minimum": 1,
      "type": "integer"
    },
    "windowDays": {
      "description": "Analytics window in days, 1 to 90. Defaults to the configured frecency window.",
      "maximum": 90,
      "minimum": 1,
      "type": "integer"
    }
  },
  "type": "object"
}
```

## frecency_verified_action

Execute one allowlisted inner command (launcher mutations, appAction launch/appInfo, selectPage, tap/longPress/setText/scroll, accessibilityAction, notificationManage; intent owner-only) through the full grant pipeline under your actor, then poll a postcondition (foregroundPackage, launcherPage, semanticNodePresent/Absent, accessibilityNodePresent, notificationAbsent, configRevision, deviceState, packageInstalled/Absent) until it holds or timeoutMilliseconds expires. Result state is verified, unverified (observed only through a coarse/unavailable source, never claimed as proof), timeout with last observed state, or action_failed. There is no presence/in-hand gate (removed in 0.53): input injection runs when grants, policy and the phone-only gates allow it, including while the phone is in hand. Needs explicit command.verifiedAction plus the inner command and postcondition read grants; no bundle includes it.

Ordinary command: `verifiedAction`. [Token scope definitions](token-permissions.md#verifiedaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("verifiedAction", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `object` | `Not declared` | Inner action object: {type, request} with the inner command type and its fields. |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `pollIntervalMilliseconds` | No | `integer` | `250` | Postcondition poll interval, 50 to 5000 ms. Defaults to 250. {"maximum": 5000, "minimum": 50} |
| `postcondition` | Yes | `object` | `Not declared` | Postcondition object: {kind, packageName?, pageId?, semanticId?, text?, revision?, changedFromActionStart?, field?, value?}. |
| `timeoutMilliseconds` | No | `integer` | `5000` | Postcondition timeout, 100 to 60000 ms. Defaults to 5000. {"maximum": 60000, "minimum": 100} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "Inner action object: {type, request} with the inner command type and its fields.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "pollIntervalMilliseconds": {
      "default": 250,
      "description": "Postcondition poll interval, 50 to 5000 ms. Defaults to 250.",
      "maximum": 5000,
      "minimum": 50,
      "type": "integer"
    },
    "postcondition": {
      "description": "Postcondition object: {kind, packageName?, pageId?, semanticId?, text?, revision?, changedFromActionStart?, field?, value?}.",
      "type": "object"
    },
    "timeoutMilliseconds": {
      "default": 5000,
      "description": "Postcondition timeout, 100 to 60000 ms. Defaults to 5000.",
      "maximum": 60000,
      "minimum": 100,
      "type": "integer"
    }
  },
  "required": [
    "action",
    "postcondition"
  ],
  "type": "object"
}
```

## frecency_wait_for

Wait up to a bounded interval for one semantic ID to appear in the launcher snapshot.

Ordinary command: `waitFor`. [Token scope definitions](token-permissions.md#waitfor). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("waitFor", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from frecency_snapshot. {"maxLength": 256} |
| `timeoutMilliseconds` | Yes | `integer` | `Not declared` | Maximum time to wait for the semantic ID, in milliseconds. {"maximum": 5000, "minimum": 1} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "semanticId": {
      "description": "Stable Frecency semantic ID from frecency_snapshot.",
      "maxLength": 256,
      "type": "string"
    },
    "timeoutMilliseconds": {
      "description": "Maximum time to wait for the semantic ID, in milliseconds.",
      "maximum": 5000,
      "minimum": 1,
      "type": "integer"
    }
  },
  "required": [
    "semanticId",
    "timeoutMilliseconds"
  ],
  "type": "object"
}
```

## frecency_widget_get

Read one widget by its stable H/V widget address.

Ordinary command: `widgetGet`. [Token scope definitions](token-permissions.md#widgetget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("widgetGet", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "widgetAddress"
  ],
  "type": "object"
}
```

## frecency_widget_manage

Widget structure management by widgetAddress from frecency_home_get or frecency_widget_get. action delete: confirm true; provider widgets release their appWidgetId; the echoed title is null for a hidden placed app/provider widget without hidden authority. action patch: at least one of title, enabled, locked, style (object, or null to clear the override), size {columnSpan?, rowSpan?} (every type: resize anchored at the current cell, either span may be omitted, validated against the grid and collisions like frecency_widget_resize), options {columns?, iconSizeDp?, showLabels?} (unified icon-grid density: columns 2 to 8 or null for auto, iconSizeDp 24 to 96 or null for auto, showLabels boolean or null for the default; html stores it in state.options, suggestions/appGroup/categories render it natively, app takes iconSizeDp/showLabels only, provider widgets reject options as they have no icon grid; size and options are reported by frecency_widget_get and frecency_home_get for every widget), component (app widgets only: retarget), displayStyle (app only: iconLabel, button, buttonIconLabel), components (appGroup only: 1 to 32 unique components in configured order), autoSort (appGroup only: true frecency+prediction member order, false configured order, null global chrome groupAutoSort default; reported by frecency_widget_get), showTitle (HTML widgets only: native title label above the widget, default false; reported by frecency_widget_get), showWhyLabels and maxCount (suggestions widgets only: why-label visibility, default true, and a 1 to 8 cap or null for span-derived Auto; both reported by frecency_widget_get), topCount and showSearch (categories widgets only: top-frecency row size 0 to 16 or null for one row of the column count, and search-field visibility, default true; both reported by frecency_widget_get). Title patch also renames provider widgets. Fields invalid for the widget type are rejected. action saveToLibrary: HTML widgets only, packageId names the template; replacing an existing package needs confirm true. A locked page or widget refuses delete and patch, except a patch whose only field is locked false. Blocked in safe mode.

Ordinary command: `widgetManage`. [Token scope definitions](token-permissions.md#widgetmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("widgetManage", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `action` | Yes | `string` | `Not declared` | One of delete, patch, or saveToLibrary. {"enum": ["delete", "patch", "saveToLibrary"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `autoSort` | No | `boolean` | `Not declared` | App-group member auto-sort for widgetManage patch: true forces frecency+prediction order, false keeps configured order, null follows the global chrome groupAutoSort default. |
| `component` | No | `string` | `Not declared` | Flattened Android component from frecency_app_catalogue, such as com.example/com.example.MainActivity. {"maxLength": 512} |
| `components` | No | `array` | `Not declared` | Required for appGroup. Unique Android component strings from frecency_app_catalogue, in display order. {"maxItems": 32, "minItems": 1} |
| `confirm` | No | `boolean` | `Not declared` | Must be true for destructive actions (page/widget delete, replacing a library package). |
| `displayStyle` | No | `string` | `Not declared` | App widget display style: iconLabel, button, or buttonIconLabel. {"maxLength": 32} |
| `enabled` | No | `boolean` | `Not declared` | New enabled state for widgetManage patch. |
| `locked` | No | `boolean` | `Not declared` | New lock state. Required for pageManage lock; optional patch field for widgetManage. |
| `maxCount` | No | `integer` | `Not declared` | Suggestions widget maximum shown count for widgetManage patch: 1 to 8, or null for Auto (span-derived capacity). {"maximum": 8, "minimum": 1} |
| `options` | No | `object` | `Not declared` | Unified icon-grid options for widgetManage patch: {columns?, iconSizeDp?, showLabels?}; omitted fields keep their value, null resets to auto/default. HTML stores options in state.options (selfWidget.state.options); suggestions, appGroup and categories render columns/iconSizeDp/showLabels natively; app accepts iconSizeDp/showLabels only; provider widgets reject options (no icon grid). Reported by frecency_widget_get/home_get with a supported flag. |
| `packageId` | No | `string` | `Not declared` | Widget-library template package ID from frecency_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package. {"maxLength": 80} |
| `showSearch` | No | `boolean` | `Not declared` | Categories widget search-field visibility for widgetManage patch (default true). |
| `showTitle` | No | `boolean` | `Not declared` | HTML widget native title label visibility for widgetManage patch (default false). |
| `showWhyLabels` | No | `boolean` | `Not declared` | Suggestions widget why-label visibility for widgetManage patch (default true). |
| `size` | No | `object` | `Not declared` | Unified widget size for widgetManage patch, every type: {columnSpan?, rowSpan?} grid spans, either may be omitted to keep it. Resizes anchored at the current cell; grid_bounds/grid_collision reject and write nothing, like frecency_widget_resize. |
| `style` | No | `object` | `Not declared` | Widget style override object in configuration style shape, or null to clear it. See frecency_widget_get style output. |
| `title` | No | `string` | `Not declared` | Optional appGroup/categories label. Omit it to use the default label. {"maxLength": 8192} |
| `topCount` | No | `integer` | `Not declared` | Categories widget top-frecency row size for widgetManage patch: 0 to 16, or null for one row of the effective column count. {"maximum": 16, "minimum": 0} |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "action": {
      "description": "One of delete, patch, or saveToLibrary.",
      "enum": [
        "delete",
        "patch",
        "saveToLibrary"
      ],
      "maxLength": 32,
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "autoSort": {
      "description": "App-group member auto-sort for widgetManage patch: true forces frecency+prediction order, false keeps configured order, null follows the global chrome groupAutoSort default.",
      "type": "boolean"
    },
    "component": {
      "description": "Flattened Android component from frecency_app_catalogue, such as com.example/com.example.MainActivity.",
      "maxLength": 512,
      "type": "string"
    },
    "components": {
      "description": "Required for appGroup. Unique Android component strings from frecency_app_catalogue, in display order.",
      "items": {
        "maxLength": 512,
        "type": "string"
      },
      "maxItems": 32,
      "minItems": 1,
      "type": "array"
    },
    "confirm": {
      "description": "Must be true for destructive actions (page/widget delete, replacing a library package).",
      "type": "boolean"
    },
    "displayStyle": {
      "description": "App widget display style: iconLabel, button, or buttonIconLabel.",
      "maxLength": 32,
      "type": "string"
    },
    "enabled": {
      "description": "New enabled state for widgetManage patch.",
      "type": "boolean"
    },
    "locked": {
      "description": "New lock state. Required for pageManage lock; optional patch field for widgetManage.",
      "type": "boolean"
    },
    "maxCount": {
      "description": "Suggestions widget maximum shown count for widgetManage patch: 1 to 8, or null for Auto (span-derived capacity).",
      "maximum": 8,
      "minimum": 1,
      "type": "integer"
    },
    "options": {
      "additionalProperties": false,
      "description": "Unified icon-grid options for widgetManage patch: {columns?, iconSizeDp?, showLabels?}; omitted fields keep their value, null resets to auto/default. HTML stores options in state.options (selfWidget.state.options); suggestions, appGroup and categories render columns/iconSizeDp/showLabels natively; app accepts iconSizeDp/showLabels only; provider widgets reject options (no icon grid). Reported by frecency_widget_get/home_get with a supported flag.",
      "properties": {
        "columns": {
          "description": "Icon-grid columns 2 to 8, or null for auto.",
          "maximum": 8,
          "minimum": 2,
          "type": "integer"
        },
        "iconSizeDp": {
          "description": "Icon size in dp 24 to 96, or null for auto.",
          "maximum": 96,
          "minimum": 24,
          "type": "integer"
        },
        "showLabels": {
          "description": "Show app labels under icons, or null for the default (true). Why-labels stay separate (showWhyLabels).",
          "type": "boolean"
        }
      },
      "type": "object"
    },
    "packageId": {
      "description": "Widget-library template package ID from frecency_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package.",
      "maxLength": 80,
      "type": "string"
    },
    "showSearch": {
      "description": "Categories widget search-field visibility for widgetManage patch (default true).",
      "type": "boolean"
    },
    "showTitle": {
      "description": "HTML widget native title label visibility for widgetManage patch (default false).",
      "type": "boolean"
    },
    "showWhyLabels": {
      "description": "Suggestions widget why-label visibility for widgetManage patch (default true).",
      "type": "boolean"
    },
    "size": {
      "additionalProperties": false,
      "description": "Unified widget size for widgetManage patch, every type: {columnSpan?, rowSpan?} grid spans, either may be omitted to keep it. Resizes anchored at the current cell; grid_bounds/grid_collision reject and write nothing, like frecency_widget_resize.",
      "properties": {
        "columnSpan": {
          "description": "New column span, 1 to 12.",
          "maximum": 12,
          "minimum": 1,
          "type": "integer"
        },
        "rowSpan": {
          "description": "New row span, 1 to 12.",
          "maximum": 12,
          "minimum": 1,
          "type": "integer"
        }
      },
      "type": "object"
    },
    "style": {
      "description": "Widget style override object in configuration style shape, or null to clear it. See frecency_widget_get style output.",
      "type": "object"
    },
    "title": {
      "description": "Optional appGroup/categories label. Omit it to use the default label.",
      "maxLength": 8192,
      "type": "string"
    },
    "topCount": {
      "description": "Categories widget top-frecency row size for widgetManage patch: 0 to 16, or null for one row of the effective column count.",
      "maximum": 16,
      "minimum": 0,
      "type": "integer"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "action",
    "widgetAddress"
  ],
  "type": "object"
}
```

## frecency_widget_move

Move one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

Ordinary command: `widgetMove`. [Token scope definitions](token-permissions.md#widgetmove). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("widgetMove", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `cell` | Yes | `object` | `Not declared` | Grid rectangle with column, row, columnSpan, and rowSpan. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "cell": {
      "description": "Grid rectangle with column, row, columnSpan, and rowSpan.",
      "type": "object"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "widgetAddress",
    "cell"
  ],
  "type": "object"
}
```

## frecency_widget_resize

Resize one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

Ordinary command: `widgetResize`. [Token scope definitions](token-permissions.md#widgetresize). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await frecency.command("widgetResize", fields)`. `fields` must contain the required parameters below. WebView `command` unwraps `result`; HTTP/WebSocket requests return the complete response envelope. [JavaScript methods](javascript-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `_ack` | No | `boolean` | `false` | Slim ack instead of full result; stripped before dispatch. |
| `_fields` | No | `array` | `Not declared` | Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack. {"maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Owner permission recovery; never grants or retries. |
| `cell` | Yes | `object` | `Not declared` | Grid rectangle with column, row, columnSpan, and rowSpan. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "properties": {
    "_ack": {
      "default": false,
      "description": "Slim ack instead of full result; stripped before dispatch.",
      "type": "boolean"
    },
    "_fields": {
      "description": "Return only these result field paths (dot-separated; numeric segments index arrays). Stripped before dispatch; outcome scalars always kept. Takes precedence over _ack.",
      "items": {
        "maxLength": 128,
        "type": "string"
      },
      "maxItems": 32,
      "type": "array"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Owner permission recovery; never grants or retries.",
      "type": "boolean"
    },
    "cell": {
      "description": "Grid rectangle with column, row, columnSpan, and rowSpan.",
      "type": "object"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "maxLength": 256,
      "type": "string"
    }
  },
  "required": [
    "widgetAddress",
    "cell"
  ],
  "type": "object"
}
```
