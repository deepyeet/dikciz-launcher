---
title: "Command reference"
description: "Look up every discovered MCP tool and ordinary command, with complete input schemas, parameters, defaults, bounds and language invocations."
permalink: /command-reference/
nav_order: 3
parent: "Remote control"
---

# Command reference

<!-- Regenerate with make dikciz-command-docs from captured tools/list discovery. -->

This reference contains 352 discovered MCP tools and their complete input schemas. Discovery from the installed build is authoritative. Transport-independent procedures, Android permissions and results are described in the [automation guide](automation-control.md), [documentation index](index.md) and focused task guides. MCP tools use the same ordinary commands as HTTP, WebSocket, HTML and Lua. The [developer manual](developer-manual.md) defines runtimes, results and the task-guide index. [JavaScript](javascript-api.md), [Lua](lua-api.md), [typed actions](typed-actions.md) and [token permissions](token-permissions.md) provide the language and authorization contracts.

Schemas include nested fields, required values, defaults and bounds. autoRequestPermissions requests owner review; it never grants access or retries the operation. Inspect returned state and errors before continuing.

## Command index

| Ordinary command | MCP tool |
| --- | --- |
| [`accessibilityAction`](#dikciz_accessibility_action) | [`dikciz_accessibility_action`](#dikciz_accessibility_action) |
| [`accessibilityGesture`](#dikciz_accessibility_gesture) | [`dikciz_accessibility_gesture`](#dikciz_accessibility_gesture) |
| [`accessibilityGlobalAction`](#dikciz_accessibility_global_action) | [`dikciz_accessibility_global_action`](#dikciz_accessibility_global_action) |
| [`accessibilitySnapshot`](#dikciz_accessibility_snapshot) | [`dikciz_accessibility_snapshot`](#dikciz_accessibility_snapshot) |
| [`activityCancel`](#dikciz_activity_cancel) | [`dikciz_activity_cancel`](#dikciz_activity_cancel) |
| [`activityConfigure`](#dikciz_activity_configure) | [`dikciz_activity_configure`](#dikciz_activity_configure) |
| [`activityRead`](#dikciz_activity_read) | [`dikciz_activity_read`](#dikciz_activity_read) |
| [`addWidget`](#dikciz_add_widget) | [`dikciz_add_widget`](#dikciz_add_widget) |
| [`agentCardManage`](#dikciz_agent_card_manage) | [`dikciz_agent_card_manage`](#dikciz_agent_card_manage) |
| [`agentCardPost`](#dikciz_agent_card_post) | [`dikciz_agent_card_post`](#dikciz_agent_card_post) |
| [`agentCardsList`](#dikciz_agent_cards_list) | [`dikciz_agent_cards_list`](#dikciz_agent_cards_list) |
| [`agentCardsPolicy`](#dikciz_agent_cards_policy) | [`dikciz_agent_cards_policy`](#dikciz_agent_cards_policy) |
| [`androidApiCallback`](#dikciz_android_api_callback) | [`dikciz_android_api_callback`](#dikciz_android_api_callback) |
| [`androidApiDiscover`](#dikciz_android_api_discover) | [`dikciz_android_api_discover`](#dikciz_android_api_discover) |
| [`androidApiInvoke`](#dikciz_android_api_invoke) | [`dikciz_android_api_invoke`](#dikciz_android_api_invoke) |
| [`androidApiObjects`](#dikciz_android_api_objects) | [`dikciz_android_api_objects`](#dikciz_android_api_objects) |
| [`androidApiRead`](#dikciz_android_api_read) | [`dikciz_android_api_read`](#dikciz_android_api_read) |
| [`androidApiRelease`](#dikciz_android_api_release) | [`dikciz_android_api_release`](#dikciz_android_api_release) |
| [`apkInstall`](#dikciz_apk_install) | [`dikciz_apk_install`](#dikciz_apk_install) |
| [`apkInstallCancel`](#dikciz_apk_install_cancel) | [`dikciz_apk_install_cancel`](#dikciz_apk_install_cancel) |
| [`apkInstallSet`](#dikciz_apk_install_set) | [`dikciz_apk_install_set`](#dikciz_apk_install_set) |
| [`apkInstallStatus`](#dikciz_apk_install_status) | [`dikciz_apk_install_status`](#dikciz_apk_install_status) |
| [`appAction`](#dikciz_app_action) | [`dikciz_app_action`](#dikciz_app_action) |
| [`appCatalogue`](#dikciz_app_catalogue) | [`dikciz_app_catalogue`](#dikciz_app_catalogue) |
| [`appIcon`](#dikciz_app_icon) | [`dikciz_app_icon`](#dikciz_app_icon) |
| [`appShortcuts`](#dikciz_app_shortcuts) | [`dikciz_app_shortcuts`](#dikciz_app_shortcuts) |
| [`appStateMachineActivate`](#dikciz_app_state_machine_activate) | [`dikciz_app_state_machine_activate`](#dikciz_app_state_machine_activate) |
| [`appStateMachineAdvance`](#dikciz_app_state_machine_advance) | [`dikciz_app_state_machine_advance`](#dikciz_app_state_machine_advance) |
| [`appStateMachineDelete`](#dikciz_app_state_machine_delete) | [`dikciz_app_state_machine_delete`](#dikciz_app_state_machine_delete) |
| [`appStateMachineRead`](#dikciz_app_state_machine_read) | [`dikciz_app_state_machine_read`](#dikciz_app_state_machine_read) |
| [`appStateMachineSave`](#dikciz_app_state_machine_save) | [`dikciz_app_state_machine_save`](#dikciz_app_state_machine_save) |
| [`appStateMachineStatus`](#dikciz_app_state_machine_status) | [`dikciz_app_state_machine_status`](#dikciz_app_state_machine_status) |
| [`appStateMachineValidate`](#dikciz_app_state_machine_validate) | [`dikciz_app_state_machine_validate`](#dikciz_app_state_machine_validate) |
| [`appStateMachinesList`](#dikciz_app_state_machines_list) | [`dikciz_app_state_machines_list`](#dikciz_app_state_machines_list) |
| [`appearanceGet`](#dikciz_appearance_get) | [`dikciz_appearance_get`](#dikciz_appearance_get) |
| [`appearanceSet`](#dikciz_appearance_set) | [`dikciz_appearance_set`](#dikciz_appearance_set) |
| [`assistantLibrary`](#dikciz_assistant_library) | [`dikciz_assistant_library`](#dikciz_assistant_library) |
| [`assistantLibraryManage`](#dikciz_assistant_library_manage) | [`dikciz_assistant_library_manage`](#dikciz_assistant_library_manage) |
| [`assistantLibraryValidate`](#dikciz_assistant_library_validate) | [`dikciz_assistant_library_validate`](#dikciz_assistant_library_validate) |
| [`audioDevices`](#dikciz_audio_devices) | [`dikciz_audio_devices`](#dikciz_audio_devices) |
| [`audioPlayback`](#dikciz_audio_playback) | [`dikciz_audio_playback`](#dikciz_audio_playback) |
| [`automationDispatch`](#dikciz_automation_dispatch) | [`dikciz_automation_dispatch`](#dikciz_automation_dispatch) |
| [`automationHistory`](#dikciz_automation_history) | [`dikciz_automation_history`](#dikciz_automation_history) |
| [`automationHistoryEvent`](#dikciz_automation_history_event) | [`dikciz_automation_history_event`](#dikciz_automation_history_event) |
| [`automationRuleDelete`](#dikciz_automation_rule_delete) | [`dikciz_automation_rule_delete`](#dikciz_automation_rule_delete) |
| [`automationRulePreview`](#dikciz_automation_rule_preview) | [`dikciz_automation_rule_preview`](#dikciz_automation_rule_preview) |
| [`automationRuleSave`](#dikciz_automation_rule_save) | [`dikciz_automation_rule_save`](#dikciz_automation_rule_save) |
| [`automationRulesList`](#dikciz_automation_rules_list) | [`dikciz_automation_rules_list`](#dikciz_automation_rules_list) |
| [`automationServiceSync`](#dikciz_automation_service_sync) | [`dikciz_automation_service_sync`](#dikciz_automation_service_sync) |
| [`automationSimulate`](#dikciz_automation_simulate) | [`dikciz_automation_simulate`](#dikciz_automation_simulate) |
| [`automationStatus`](#dikciz_automation_status) | [`dikciz_automation_status`](#dikciz_automation_status) |
| [`automationTrigger`](#dikciz_automation_trigger) | [`dikciz_automation_trigger`](#dikciz_automation_trigger) |
| [`backupCreate`](#dikciz_backup_create) | [`dikciz_backup_create`](#dikciz_backup_create) |
| [`backupPreview`](#dikciz_backup_preview) | [`dikciz_backup_preview`](#dikciz_backup_preview) |
| [`backupRestore`](#dikciz_backup_restore) | [`dikciz_backup_restore`](#dikciz_backup_restore) |
| [`backupsList`](#dikciz_backups_list) | [`dikciz_backups_list`](#dikciz_backups_list) |
| [`bluetoothDevices`](#dikciz_bluetooth_devices) | [`dikciz_bluetooth_devices`](#dikciz_bluetooth_devices) |
| [`bluetoothExchange`](#dikciz_bluetooth_exchange) | [`dikciz_bluetooth_exchange`](#dikciz_bluetooth_exchange) |
| [`bluetoothGatt`](#dikciz_bluetooth_gatt) | [`dikciz_bluetooth_gatt`](#dikciz_bluetooth_gatt) |
| [`bluetoothPair`](#dikciz_bluetooth_pair) | [`dikciz_bluetooth_pair`](#dikciz_bluetooth_pair) |
| [`bluetoothScan`](#dikciz_bluetooth_scan) | [`dikciz_bluetooth_scan`](#dikciz_bluetooth_scan) |
| [`bridgesGet`](#dikciz_bridges_get) | [`dikciz_bridges_get`](#dikciz_bridges_get) |
| [`bridgesUpdate`](#dikciz_bridges_update) | [`dikciz_bridges_update`](#dikciz_bridges_update) |
| [`callAudio`](#dikciz_call_audio) | [`dikciz_call_audio`](#dikciz_call_audio) |
| [`callControl`](#dikciz_call_control) | [`dikciz_call_control`](#dikciz_call_control) |
| [`cameraCapabilities`](#dikciz_camera_capabilities) | [`dikciz_camera_capabilities`](#dikciz_camera_capabilities) |
| [`cameraCapture`](#dikciz_camera_capture) | [`dikciz_camera_capture`](#dikciz_camera_capture) |
| [`cameraList`](#dikciz_camera_list) | [`dikciz_camera_list`](#dikciz_camera_list) |
| [`cameraVideoRecord`](#dikciz_camera_video_record) | [`dikciz_camera_video_record`](#dikciz_camera_video_record) |
| [`capabilities`](#dikciz_capabilities) | [`dikciz_capabilities`](#dikciz_capabilities) |
| [`chromeGet`](#dikciz_chrome_get) | [`dikciz_chrome_get`](#dikciz_chrome_get) |
| [`chromeSet`](#dikciz_chrome_set) | [`dikciz_chrome_set`](#dikciz_chrome_set) |
| [`clipboardGet`](#dikciz_clipboard_get) | [`dikciz_clipboard_get`](#dikciz_clipboard_get) |
| [`clipboardSet`](#dikciz_clipboard_set) | [`dikciz_clipboard_set`](#dikciz_clipboard_set) |
| [`configDiff`](#dikciz_config_diff) | [`dikciz_config_diff`](#dikciz_config_diff) |
| [`configGet`](#dikciz_config_get) | [`dikciz_config_get`](#dikciz_config_get) |
| [`configReplace`](#dikciz_config_replace) | [`dikciz_config_replace`](#dikciz_config_replace) |
| [`reset`](#dikciz_config_reset) | [`dikciz_config_reset`](#dikciz_config_reset) |
| [`configSeed`](#dikciz_config_seed) | [`dikciz_config_seed`](#dikciz_config_seed) |
| [`configSyncApply`](#dikciz_config_sync_apply) | [`dikciz_config_sync_apply`](#dikciz_config_sync_apply) |
| [`configSyncPublish`](#dikciz_config_sync_publish) | [`dikciz_config_sync_publish`](#dikciz_config_sync_publish) |
| [`configSyncStatus`](#dikciz_config_sync_status) | [`dikciz_config_sync_status`](#dikciz_config_sync_status) |
| [`configValidate`](#dikciz_config_validate) | [`dikciz_config_validate`](#dikciz_config_validate) |
| [`contentBatch`](#dikciz_content_batch) | [`dikciz_content_batch`](#dikciz_content_batch) |
| [`contentQuery`](#dikciz_content_query) | [`dikciz_content_query`](#dikciz_content_query) |
| [`contentWrite`](#dikciz_content_write) | [`dikciz_content_write`](#dikciz_content_write) |
| [`contextModeActivate`](#dikciz_context_mode_activate) | [`dikciz_context_mode_activate`](#dikciz_context_mode_activate) |
| [`contextModesGet`](#dikciz_context_modes_get) | [`dikciz_context_modes_get`](#dikciz_context_modes_get) |
| [`contextModesUpdate`](#dikciz_context_modes_update) | [`dikciz_context_modes_update`](#dikciz_context_modes_update) |
| [`controlPortsGet`](#dikciz_control_ports_get) | [`dikciz_control_ports_get`](#dikciz_control_ports_get) |
| [`controlPortsSet`](#dikciz_control_ports_set) | [`dikciz_control_ports_set`](#dikciz_control_ports_set) |
| [`controlStatus`](#dikciz_control_status) | [`dikciz_control_status`](#dikciz_control_status) |
| [`crashLogs`](#dikciz_crash_logs) | [`dikciz_crash_logs`](#dikciz_crash_logs) |
| [`customAppAlert`](#dikciz_custom_app_alert) | [`dikciz_custom_app_alert`](#dikciz_custom_app_alert) |
| [`customAppControl`](#dikciz_custom_app_control) | [`dikciz_custom_app_control`](#dikciz_custom_app_control) |
| [`customAppEvent`](#dikciz_custom_app_event) | [`dikciz_custom_app_event`](#dikciz_custom_app_event) |
| [`customAppInstall`](#dikciz_custom_app_install) | [`dikciz_custom_app_install`](#dikciz_custom_app_install) |
| [`customAppRead`](#dikciz_custom_app_read) | [`dikciz_custom_app_read`](#dikciz_custom_app_read) |
| [`customAppRuntime`](#dikciz_custom_app_runtime) | [`dikciz_custom_app_runtime`](#dikciz_custom_app_runtime) |
| [`customAppSchedule`](#dikciz_custom_app_schedule) | [`dikciz_custom_app_schedule`](#dikciz_custom_app_schedule) |
| [`customAppState`](#dikciz_custom_app_state) | [`dikciz_custom_app_state`](#dikciz_custom_app_state) |
| [`customAppsList`](#dikciz_custom_apps_list) | [`dikciz_custom_apps_list`](#dikciz_custom_apps_list) |
| [`dataProjection`](#dikciz_data_projection) | [`dikciz_data_projection`](#dikciz_data_projection) |
| [`dataSurfaceGet`](#dikciz_data_surface_get) | [`dikciz_data_surface_get`](#dikciz_data_surface_get) |
| [`dataSurfaceUpdate`](#dikciz_data_surface_update) | [`dikciz_data_surface_update`](#dikciz_data_surface_update) |
| [`deviceConnectionClose`](#dikciz_device_connection_close) | [`dikciz_device_connection_close`](#dikciz_device_connection_close) |
| [`deviceConnectionExchange`](#dikciz_device_connection_exchange) | [`dikciz_device_connection_exchange`](#dikciz_device_connection_exchange) |
| [`deviceConnectionOpen`](#dikciz_device_connection_open) | [`dikciz_device_connection_open`](#dikciz_device_connection_open) |
| [`deviceConnectionRead`](#dikciz_device_connection_read) | [`dikciz_device_connection_read`](#dikciz_device_connection_read) |
| [`deviceConnectionsList`](#dikciz_device_connections_list) | [`dikciz_device_connections_list`](#dikciz_device_connections_list) |
| [`deviceInfo`](#dikciz_device_info) | [`dikciz_device_info`](#dikciz_device_info) |
| [`deviceState`](#dikciz_device_state) | [`dikciz_device_state`](#dikciz_device_state) |
| [`diagnostics`](#dikciz_diagnostics) | [`dikciz_diagnostics`](#dikciz_diagnostics) |
| [`diagnosticsBundle`](#dikciz_diagnostics_bundle) | [`dikciz_diagnostics_bundle`](#dikciz_diagnostics_bundle) |
| [`displayScreenshot`](#dikciz_display_screenshot) | [`dikciz_display_screenshot`](#dikciz_display_screenshot) |
| [`dndGet`](#dikciz_dnd_get) | [`dikciz_dnd_get`](#dikciz_dnd_get) |
| [`dndSet`](#dikciz_dnd_set) | [`dikciz_dnd_set`](#dikciz_dnd_set) |
| [`documentScan`](#dikciz_document_scan) | [`dikciz_document_scan`](#dikciz_document_scan) |
| [`eventConsumerAck`](#dikciz_event_consumer_ack) | [`dikciz_event_consumer_ack`](#dikciz_event_consumer_ack) |
| [`eventConsumerForget`](#dikciz_event_consumer_forget) | [`dikciz_event_consumer_forget`](#dikciz_event_consumer_forget) |
| [`eventConsumerRead`](#dikciz_event_consumer_read) | [`dikciz_event_consumer_read`](#dikciz_event_consumer_read) |
| [`eventConsumersList`](#dikciz_event_consumers_list) | [`dikciz_event_consumers_list`](#dikciz_event_consumers_list) |
| [`eventJournalConfigure`](#dikciz_event_journal_configure) | [`dikciz_event_journal_configure`](#dikciz_event_journal_configure) |
| [`eventJournalRead`](#dikciz_event_journal_read) | [`dikciz_event_journal_read`](#dikciz_event_journal_read) |
| [`eventJournalStatus`](#dikciz_event_journal_status) | [`dikciz_event_journal_status`](#dikciz_event_journal_status) |
| [`fileIndexRebuild`](#dikciz_file_index_rebuild) | [`dikciz_file_index_rebuild`](#dikciz_file_index_rebuild) |
| [`fileIndexStatus`](#dikciz_file_index_status) | [`dikciz_file_index_status`](#dikciz_file_index_status) |
| [`fileList`](#dikciz_file_list) | [`dikciz_file_list`](#dikciz_file_list) |
| [`fileManage`](#dikciz_file_manage) | [`dikciz_file_manage`](#dikciz_file_manage) |
| [`fileMkdir`](#dikciz_file_mkdir) | [`dikciz_file_mkdir`](#dikciz_file_mkdir) |
| [`fileRead`](#dikciz_file_read) | [`dikciz_file_read`](#dikciz_file_read) |
| [`fileWrite`](#dikciz_file_write) | [`dikciz_file_write`](#dikciz_file_write) |
| [`find`](#dikciz_find) | [`dikciz_find`](#dikciz_find) |
| [`frecencyExplain`](#dikciz_frecency_explain) | [`dikciz_frecency_explain`](#dikciz_frecency_explain) |
| [`frecencyGet`](#dikciz_frecency_get) | [`dikciz_frecency_get`](#dikciz_frecency_get) |
| [`frecencyUpdate`](#dikciz_frecency_update) | [`dikciz_frecency_update`](#dikciz_frecency_update) |
| [`geocode`](#dikciz_geocode) | [`dikciz_geocode`](#dikciz_geocode) |
| [`geofenceDelete`](#dikciz_geofence_delete) | [`dikciz_geofence_delete`](#dikciz_geofence_delete) |
| [`geofenceSave`](#dikciz_geofence_save) | [`dikciz_geofence_save`](#dikciz_geofence_save) |
| [`geofencesList`](#dikciz_geofences_list) | [`dikciz_geofences_list`](#dikciz_geofences_list) |
| [`gesturesGet`](#dikciz_gestures_get) | [`dikciz_gestures_get`](#dikciz_gestures_get) |
| [`gesturesUpdate`](#dikciz_gestures_update) | [`dikciz_gestures_update`](#dikciz_gestures_update) |
| [`gnssStatus`](#dikciz_gnss_status) | [`dikciz_gnss_status`](#dikciz_gnss_status) |
| [`gridSet`](#dikciz_grid_set) | [`dikciz_grid_set`](#dikciz_grid_set) |
| [`healthPermissionsRequest`](#dikciz_health_permissions_request) | [`dikciz_health_permissions_request`](#dikciz_health_permissions_request) |
| [`healthRecordsAggregate`](#dikciz_health_records_aggregate) | [`dikciz_health_records_aggregate`](#dikciz_health_records_aggregate) |
| [`healthRecordsCatalogue`](#dikciz_health_records_catalogue) | [`dikciz_health_records_catalogue`](#dikciz_health_records_catalogue) |
| [`healthRecordsDelete`](#dikciz_health_records_delete) | [`dikciz_health_records_delete`](#dikciz_health_records_delete) |
| [`healthRecordsRead`](#dikciz_health_records_read) | [`dikciz_health_records_read`](#dikciz_health_records_read) |
| [`healthRecordsWrite`](#dikciz_health_records_write) | [`dikciz_health_records_write`](#dikciz_health_records_write) |
| [`homeGet`](#dikciz_home_get) | [`dikciz_home_get`](#dikciz_home_get) |
| [`htmlWidgetRendererCrash`](#dikciz_html_widget_renderer_crash) | [`dikciz_html_widget_renderer_crash`](#dikciz_html_widget_renderer_crash) |
| [`imageRecognize`](#dikciz_image_recognize) | [`dikciz_image_recognize`](#dikciz_image_recognize) |
| [`imageStreamForget`](#dikciz_image_stream_forget) | [`dikciz_image_stream_forget`](#dikciz_image_stream_forget) |
| [`imageStreamRead`](#dikciz_image_stream_read) | [`dikciz_image_stream_read`](#dikciz_image_stream_read) |
| [`imageStreamStart`](#dikciz_image_stream_start) | [`dikciz_image_stream_start`](#dikciz_image_stream_start) |
| [`imageStreamStop`](#dikciz_image_stream_stop) | [`dikciz_image_stream_stop`](#dikciz_image_stream_stop) |
| [`imageStreamsList`](#dikciz_image_streams_list) | [`dikciz_image_streams_list`](#dikciz_image_streams_list) |
| [`intent`](#dikciz_intent) | [`dikciz_intent`](#dikciz_intent) |
| [`intentCatalogue`](#dikciz_intent_catalogue) | [`dikciz_intent_catalogue`](#dikciz_intent_catalogue) |
| [`intentTyped`](#dikciz_intent_typed) | [`dikciz_intent_typed`](#dikciz_intent_typed) |
| [`jobCancel`](#dikciz_job_cancel) | [`dikciz_job_cancel`](#dikciz_job_cancel) |
| [`jobStart`](#dikciz_job_start) | [`dikciz_job_start`](#dikciz_job_start) |
| [`jobStatus`](#dikciz_job_status) | [`dikciz_job_status`](#dikciz_job_status) |
| [`jobsList`](#dikciz_jobs_list) | [`dikciz_jobs_list`](#dikciz_jobs_list) |
| [`journeyControl`](#dikciz_journey_control) | [`dikciz_journey_control`](#dikciz_journey_control) |
| [`journeyDelete`](#dikciz_journey_delete) | [`dikciz_journey_delete`](#dikciz_journey_delete) |
| [`journeyRead`](#dikciz_journey_read) | [`dikciz_journey_read`](#dikciz_journey_read) |
| [`journeysList`](#dikciz_journeys_list) | [`dikciz_journeys_list`](#dikciz_journeys_list) |
| [`keepAwake`](#dikciz_keep_awake) | [`dikciz_keep_awake`](#dikciz_keep_awake) |
| [`keepAwakeRelease`](#dikciz_keep_awake_release) | [`dikciz_keep_awake_release`](#dikciz_keep_awake_release) |
| [`launchApp`](#dikciz_launch_app) | [`dikciz_launch_app`](#dikciz_launch_app) |
| [`launcherCatalogue`](#dikciz_launcher_catalogue) | [`dikciz_launcher_catalogue`](#dikciz_launcher_catalogue) |
| [`launcherHandoff`](#dikciz_launcher_handoff) | [`dikciz_launcher_handoff`](#dikciz_launcher_handoff) |
| [`launcherLogsTail`](#dikciz_launcher_logs_tail) | [`dikciz_launcher_logs_tail`](#dikciz_launcher_logs_tail) |
| [`layoutApply`](#dikciz_layout_apply) | [`dikciz_layout_apply`](#dikciz_layout_apply) |
| [`lifecycleGet`](#dikciz_lifecycle_get) | [`dikciz_lifecycle_get`](#dikciz_lifecycle_get) |
| [`lifecycleStatus`](#dikciz_lifecycle_status) | [`dikciz_lifecycle_status`](#dikciz_lifecycle_status) |
| [`lifecycleUpdate`](#dikciz_lifecycle_update) | [`dikciz_lifecycle_update`](#dikciz_lifecycle_update) |
| [`limitsGet`](#dikciz_limits_get) | [`dikciz_limits_get`](#dikciz_limits_get) |
| [`limitsSet`](#dikciz_limits_set) | [`dikciz_limits_set`](#dikciz_limits_set) |
| [`listenerHeal`](#dikciz_listener_heal) | [`dikciz_listener_heal`](#dikciz_listener_heal) |
| [`listenerKeepaliveGet`](#dikciz_listener_keepalive_get) | [`dikciz_listener_keepalive_get`](#dikciz_listener_keepalive_get) |
| [`listenerKeepaliveSet`](#dikciz_listener_keepalive_set) | [`dikciz_listener_keepalive_set`](#dikciz_listener_keepalive_set) |
| [`listenerStatus`](#dikciz_listener_status) | [`dikciz_listener_status`](#dikciz_listener_status) |
| [`locationGet`](#dikciz_location_get) | [`dikciz_location_get`](#dikciz_location_get) |
| [`loggingGet`](#dikciz_logging_get) | [`dikciz_logging_get`](#dikciz_logging_get) |
| [`loggingSet`](#dikciz_logging_set) | [`dikciz_logging_set`](#dikciz_logging_set) |
| [`longPress`](#dikciz_long_press) | [`dikciz_long_press`](#dikciz_long_press) |
| [`mediaControl`](#dikciz_media_control) | [`dikciz_media_control`](#dikciz_media_control) |
| [`mediaSessionsList`](#dikciz_media_sessions_list) | [`dikciz_media_sessions_list`](#dikciz_media_sessions_list) |
| [`microphoneRecord`](#dikciz_microphone_record) | [`dikciz_microphone_record`](#dikciz_microphone_record) |
| [`microphoneSession`](#dikciz_microphone_session) | [`dikciz_microphone_session`](#dikciz_microphone_session) |
| [`microphoneStreamForget`](#dikciz_microphone_stream_forget) | [`dikciz_microphone_stream_forget`](#dikciz_microphone_stream_forget) |
| [`microphoneStreamRead`](#dikciz_microphone_stream_read) | [`dikciz_microphone_stream_read`](#dikciz_microphone_stream_read) |
| [`microphoneStreamStart`](#dikciz_microphone_stream_start) | [`dikciz_microphone_stream_start`](#dikciz_microphone_stream_start) |
| [`microphoneStreamStop`](#dikciz_microphone_stream_stop) | [`dikciz_microphone_stream_stop`](#dikciz_microphone_stream_stop) |
| [`microphoneStreamsList`](#dikciz_microphone_streams_list) | [`dikciz_microphone_streams_list`](#dikciz_microphone_streams_list) |
| [`museOpen`](#dikciz_muse_open) | [`dikciz_muse_open`](#dikciz_muse_open) |
| [`museStatus`](#dikciz_muse_status) | [`dikciz_muse_status`](#dikciz_muse_status) |
| [`nasBackupRun`](#dikciz_nas_backup_run) | [`dikciz_nas_backup_run`](#dikciz_nas_backup_run) |
| [`nativeDataStatus`](#dikciz_native_data_status) | [`dikciz_native_data_status`](#dikciz_native_data_status) |
| [`nfcRead`](#dikciz_nfc_read) | [`dikciz_nfc_read`](#dikciz_nfc_read) |
| [`nfcStatus`](#dikciz_nfc_status) | [`dikciz_nfc_status`](#dikciz_nfc_status) |
| [`nfcTransceive`](#dikciz_nfc_transceive) | [`dikciz_nfc_transceive`](#dikciz_nfc_transceive) |
| [`nfcWrite`](#dikciz_nfc_write) | [`dikciz_nfc_write`](#dikciz_nfc_write) |
| [`notificationManage`](#dikciz_notification_manage) | [`dikciz_notification_manage`](#dikciz_notification_manage) |
| [`notificationsImportant`](#dikciz_notifications_important) | [`dikciz_notifications_important`](#dikciz_notifications_important) |
| [`notificationsList`](#dikciz_notifications_list) | [`dikciz_notifications_list`](#dikciz_notifications_list) |
| [`openAutomationSetup`](#dikciz_open_automation_setup) | [`dikciz_open_automation_setup`](#dikciz_open_automation_setup) |
| [`ownShortcutsPublish`](#dikciz_own_shortcuts_publish) | [`dikciz_own_shortcuts_publish`](#dikciz_own_shortcuts_publish) |
| [`packageInfo`](#dikciz_package_info) | [`dikciz_package_info`](#dikciz_package_info) |
| [`packagesWatch`](#dikciz_packages_watch) | [`dikciz_packages_watch`](#dikciz_packages_watch) |
| [`pageManage`](#dikciz_page_manage) | [`dikciz_page_manage`](#dikciz_page_manage) |
| [`playbookActivate`](#dikciz_playbook_activate) | [`dikciz_playbook_activate`](#dikciz_playbook_activate) |
| [`playbookDelete`](#dikciz_playbook_delete) | [`dikciz_playbook_delete`](#dikciz_playbook_delete) |
| [`playbookRead`](#dikciz_playbook_read) | [`dikciz_playbook_read`](#dikciz_playbook_read) |
| [`playbookRollback`](#dikciz_playbook_rollback) | [`dikciz_playbook_rollback`](#dikciz_playbook_rollback) |
| [`playbookRun`](#dikciz_playbook_run) | [`dikciz_playbook_run`](#dikciz_playbook_run) |
| [`playbookRuns`](#dikciz_playbook_runs) | [`dikciz_playbook_runs`](#dikciz_playbook_runs) |
| [`playbookSave`](#dikciz_playbook_save) | [`dikciz_playbook_save`](#dikciz_playbook_save) |
| [`playbookValidate`](#dikciz_playbook_validate) | [`dikciz_playbook_validate`](#dikciz_playbook_validate) |
| [`playbooksList`](#dikciz_playbooks_list) | [`dikciz_playbooks_list`](#dikciz_playbooks_list) |
| [`policyConfirm`](#dikciz_policy_confirm) | [`dikciz_policy_confirm`](#dikciz_policy_confirm) |
| [`policyGet`](#dikciz_policy_get) | [`dikciz_policy_get`](#dikciz_policy_get) |
| [`policySimulate`](#dikciz_policy_simulate) | [`dikciz_policy_simulate`](#dikciz_policy_simulate) |
| [`policyUpdate`](#dikciz_policy_update) | [`dikciz_policy_update`](#dikciz_policy_update) |
| [`policyValidate`](#dikciz_policy_validate) | [`dikciz_policy_validate`](#dikciz_policy_validate) |
| [`presenceGet`](#dikciz_presence_get) | [`dikciz_presence_get`](#dikciz_presence_get) |
| [`privilegedAppState`](#dikciz_privileged_app_state) | [`dikciz_privileged_app_state`](#dikciz_privileged_app_state) |
| [`privilegedAppops`](#dikciz_privileged_appops) | [`dikciz_privileged_appops`](#dikciz_privileged_appops) |
| [`privilegedGet`](#dikciz_privileged_get) | [`dikciz_privileged_get`](#dikciz_privileged_get) |
| [`privilegedPermission`](#dikciz_privileged_permission) | [`dikciz_privileged_permission`](#dikciz_privileged_permission) |
| [`privilegedRole`](#dikciz_privileged_role) | [`dikciz_privileged_role`](#dikciz_privileged_role) |
| [`privilegedSetting`](#dikciz_privileged_setting) | [`dikciz_privileged_setting`](#dikciz_privileged_setting) |
| [`privilegedState`](#dikciz_privileged_state) | [`dikciz_privileged_state`](#dikciz_privileged_state) |
| [`privilegedUpdate`](#dikciz_privileged_update) | [`dikciz_privileged_update`](#dikciz_privileged_update) |
| [`profileSwitch`](#dikciz_profile_switch) | [`dikciz_profile_switch`](#dikciz_profile_switch) |
| [`profilesList`](#dikciz_profiles_list) | [`dikciz_profiles_list`](#dikciz_profiles_list) |
| [`profilesUpdate`](#dikciz_profiles_update) | [`dikciz_profiles_update`](#dikciz_profiles_update) |
| [`providerCatalogue`](#dikciz_provider_catalogue) | [`dikciz_provider_catalogue`](#dikciz_provider_catalogue) |
| [`providerManage`](#dikciz_provider_manage) | [`dikciz_provider_manage`](#dikciz_provider_manage) |
| [`remoteAccessInfo`](#dikciz_remote_access_info) | [`dikciz_remote_access_info`](#dikciz_remote_access_info) |
| [`remoteAuthDisable`](#dikciz_remote_auth_disable) | [`dikciz_remote_auth_disable`](#dikciz_remote_auth_disable) |
| [`remoteAuthEnable`](#dikciz_remote_auth_enable) | [`dikciz_remote_auth_enable`](#dikciz_remote_auth_enable) |
| [`remoteAuthStatus`](#dikciz_remote_auth_status) | [`dikciz_remote_auth_status`](#dikciz_remote_auth_status) |
| [`remoteTokens`](#dikciz_remote_tokens) | [`dikciz_remote_tokens`](#dikciz_remote_tokens) |
| [`requestDeviceAccess`](#dikciz_request_device_access) | [`dikciz_request_device_access`](#dikciz_request_device_access) |
| [`resourceControl`](#dikciz_resource_control) | [`dikciz_resource_control`](#dikciz_resource_control) |
| [`resourceUsage`](#dikciz_resource_usage) | [`dikciz_resource_usage`](#dikciz_resource_usage) |
| [`restart`](#dikciz_restart) | [`dikciz_restart`](#dikciz_restart) |
| [`roleRequest`](#dikciz_role_request) | [`dikciz_role_request`](#dikciz_role_request) |
| [`rolesList`](#dikciz_roles_list) | [`dikciz_roles_list`](#dikciz_roles_list) |
| [`screenshot`](#dikciz_screenshot) | [`dikciz_screenshot`](#dikciz_screenshot) |
| [`scriptAuthorityManage`](#dikciz_script_authority) | [`dikciz_script_authority`](#dikciz_script_authority) |
| [`scriptLogs`](#dikciz_script_logs) | [`dikciz_script_logs`](#dikciz_script_logs) |
| [`scriptManage`](#dikciz_script_manage) | [`dikciz_script_manage`](#dikciz_script_manage) |
| [`scrollBy`](#dikciz_scroll_by) | [`dikciz_scroll_by`](#dikciz_scroll_by) |
| [`scrollTo`](#dikciz_scroll_to) | [`dikciz_scroll_to`](#dikciz_scroll_to) |
| [`searchCollections`](#dikciz_search_collections) | [`dikciz_search_collections`](#dikciz_search_collections) |
| [`searchIndex`](#dikciz_search_index) | [`dikciz_search_index`](#dikciz_search_index) |
| [`searchProviderExecute`](#dikciz_search_provider_execute) | [`dikciz_search_provider_execute`](#dikciz_search_provider_execute) |
| [`searchProvidersGet`](#dikciz_search_providers_get) | [`dikciz_search_providers_get`](#dikciz_search_providers_get) |
| [`searchProvidersQuery`](#dikciz_search_providers_query) | [`dikciz_search_providers_query`](#dikciz_search_providers_query) |
| [`searchProvidersUpdate`](#dikciz_search_providers_update) | [`dikciz_search_providers_update`](#dikciz_search_providers_update) |
| [`searchQuery`](#dikciz_search_query) | [`dikciz_search_query`](#dikciz_search_query) |
| [`searchRead`](#dikciz_search_read) | [`dikciz_search_read`](#dikciz_search_read) |
| [`selectPage`](#dikciz_select_page) | [`dikciz_select_page`](#dikciz_select_page) |
| [`sensorReadings`](#dikciz_sensor_readings) | [`dikciz_sensor_readings`](#dikciz_sensor_readings) |
| [`sensorStreamRead`](#dikciz_sensor_stream_read) | [`dikciz_sensor_stream_read`](#dikciz_sensor_stream_read) |
| [`sensorStreamStart`](#dikciz_sensor_stream_start) | [`dikciz_sensor_stream_start`](#dikciz_sensor_stream_start) |
| [`sensorStreamStatus`](#dikciz_sensor_stream_status) | [`dikciz_sensor_stream_status`](#dikciz_sensor_stream_status) |
| [`sensorStreamStop`](#dikciz_sensor_stream_stop) | [`dikciz_sensor_stream_stop`](#dikciz_sensor_stream_stop) |
| [`sensorTriggerStatus`](#dikciz_sensor_trigger_status) | [`dikciz_sensor_trigger_status`](#dikciz_sensor_trigger_status) |
| [`setText`](#dikciz_set_text) | [`dikciz_set_text`](#dikciz_set_text) |
| [`shareInboxList`](#dikciz_share_inbox_list) | [`dikciz_share_inbox_list`](#dikciz_share_inbox_list) |
| [`shareInboxManage`](#dikciz_share_inbox_manage) | [`dikciz_share_inbox_manage`](#dikciz_share_inbox_manage) |
| [`shareSend`](#dikciz_share_send) | [`dikciz_share_send`](#dikciz_share_send) |
| [`shell`](#dikciz_shell) | [`dikciz_shell`](#dikciz_shell) |
| [`shellSessionForget`](#dikciz_shell_session_forget) | [`dikciz_shell_session_forget`](#dikciz_shell_session_forget) |
| [`shellSessionRead`](#dikciz_shell_session_read) | [`dikciz_shell_session_read`](#dikciz_shell_session_read) |
| [`shellSessionStart`](#dikciz_shell_session_start) | [`dikciz_shell_session_start`](#dikciz_shell_session_start) |
| [`shellSessionStop`](#dikciz_shell_session_stop) | [`dikciz_shell_session_stop`](#dikciz_shell_session_stop) |
| [`shellSessionsList`](#dikciz_shell_sessions_list) | [`dikciz_shell_sessions_list`](#dikciz_shell_sessions_list) |
| [`shellStream`](#dikciz_shell_stream) | [`dikciz_shell_stream`](#dikciz_shell_stream) |
| [`shellStreamStop`](#dikciz_shell_stream_stop) | [`dikciz_shell_stream_stop`](#dikciz_shell_stream_stop) |
| [`shizukuStatus`](#dikciz_shizuku_status) | [`dikciz_shizuku_status`](#dikciz_shizuku_status) |
| [`shortcutLaunch`](#dikciz_shortcut_launch) | [`dikciz_shortcut_launch`](#dikciz_shortcut_launch) |
| [`shortcutPin`](#dikciz_shortcut_pin) | [`dikciz_shortcut_pin`](#dikciz_shortcut_pin) |
| [`simList`](#dikciz_sim_list) | [`dikciz_sim_list`](#dikciz_sim_list) |
| [`smsSend`](#dikciz_sms_send) | [`dikciz_sms_send`](#dikciz_sms_send) |
| [`smsStatus`](#dikciz_sms_status) | [`dikciz_sms_status`](#dikciz_sms_status) |
| [`snapshot`](#dikciz_snapshot) | [`dikciz_snapshot`](#dikciz_snapshot) |
| [`sosControl`](#dikciz_sos_control) | [`dikciz_sos_control`](#dikciz_sos_control) |
| [`sosPlanSave`](#dikciz_sos_plan_save) | [`dikciz_sos_plan_save`](#dikciz_sos_plan_save) |
| [`sosPreview`](#dikciz_sos_preview) | [`dikciz_sos_preview`](#dikciz_sos_preview) |
| [`sosStatus`](#dikciz_sos_status) | [`dikciz_sos_status`](#dikciz_sos_status) |
| [`speechLanguages`](#dikciz_speech_languages) | [`dikciz_speech_languages`](#dikciz_speech_languages) |
| [`speechModelDownload`](#dikciz_speech_model_download) | [`dikciz_speech_model_download`](#dikciz_speech_model_download) |
| [`speechModelStatus`](#dikciz_speech_model_status) | [`dikciz_speech_model_status`](#dikciz_speech_model_status) |
| [`speechRecognitionStatus`](#dikciz_speech_recognition_status) | [`dikciz_speech_recognition_status`](#dikciz_speech_recognition_status) |
| [`speechRecognitionStop`](#dikciz_speech_recognition_stop) | [`dikciz_speech_recognition_stop`](#dikciz_speech_recognition_stop) |
| [`speechRecognize`](#dikciz_speech_recognize) | [`dikciz_speech_recognize`](#dikciz_speech_recognize) |
| [`speechSpeak`](#dikciz_speech_speak) | [`dikciz_speech_speak`](#dikciz_speech_speak) |
| [`speechStop`](#dikciz_speech_stop) | [`dikciz_speech_stop`](#dikciz_speech_stop) |
| [`speechStreamForget`](#dikciz_speech_stream_forget) | [`dikciz_speech_stream_forget`](#dikciz_speech_stream_forget) |
| [`speechStreamRead`](#dikciz_speech_stream_read) | [`dikciz_speech_stream_read`](#dikciz_speech_stream_read) |
| [`speechStreamStart`](#dikciz_speech_stream_start) | [`dikciz_speech_stream_start`](#dikciz_speech_stream_start) |
| [`speechStreamStop`](#dikciz_speech_stream_stop) | [`dikciz_speech_stream_stop`](#dikciz_speech_stream_stop) |
| [`speechStreamsList`](#dikciz_speech_streams_list) | [`dikciz_speech_streams_list`](#dikciz_speech_streams_list) |
| [`speechSynthesize`](#dikciz_speech_synthesize) | [`dikciz_speech_synthesize`](#dikciz_speech_synthesize) |
| [`speechVoices`](#dikciz_speech_voices) | [`dikciz_speech_voices`](#dikciz_speech_voices) |
| [`stateDiff`](#dikciz_state_diff) | [`dikciz_state_diff`](#dikciz_state_diff) |
| [`stateSnapshot`](#dikciz_state_snapshot) | [`dikciz_state_snapshot`](#dikciz_state_snapshot) |
| [`systemSetting`](#dikciz_system_setting) | [`dikciz_system_setting`](#dikciz_system_setting) |
| [`tap`](#dikciz_tap) | [`dikciz_tap`](#dikciz_tap) |
| [`taskerRun`](#dikciz_tasker_run) | [`dikciz_tasker_run`](#dikciz_tasker_run) |
| [`termuxRun`](#dikciz_termux_run) | [`dikciz_termux_run`](#dikciz_termux_run) |
| [`termuxStatus`](#dikciz_termux_status) | [`dikciz_termux_status`](#dikciz_termux_status) |
| [`themeApply`](#dikciz_theme_apply) | [`dikciz_theme_apply`](#dikciz_theme_apply) |
| [`tokenLifecycle`](#dikciz_token_lifecycle) | [`dikciz_token_lifecycle`](#dikciz_token_lifecycle) |
| [`torchControl`](#dikciz_torch_control) | [`dikciz_torch_control`](#dikciz_torch_control) |
| [`tsnetSet`](#dikciz_tsnet_set) | [`dikciz_tsnet_set`](#dikciz_tsnet_set) |
| [`tsnetStatus`](#dikciz_tsnet_status) | [`dikciz_tsnet_status`](#dikciz_tsnet_status) |
| [`uiDump`](#dikciz_ui_dump) | [`dikciz_ui_dump`](#dikciz_ui_dump) |
| [`undoApply`](#dikciz_undo_apply) | [`dikciz_undo_apply`](#dikciz_undo_apply) |
| [`undoList`](#dikciz_undo_list) | [`dikciz_undo_list`](#dikciz_undo_list) |
| [`undoPreview`](#dikciz_undo_preview) | [`dikciz_undo_preview`](#dikciz_undo_preview) |
| [`updateCheck`](#dikciz_update_check) | [`dikciz_update_check`](#dikciz_update_check) |
| [`usageAnalytics`](#dikciz_usage_analytics) | [`dikciz_usage_analytics`](#dikciz_usage_analytics) |
| [`usbDevices`](#dikciz_usb_devices) | [`dikciz_usb_devices`](#dikciz_usb_devices) |
| [`usbRequestAccess`](#dikciz_usb_request_access) | [`dikciz_usb_request_access`](#dikciz_usb_request_access) |
| [`usbTransfer`](#dikciz_usb_transfer) | [`dikciz_usb_transfer`](#dikciz_usb_transfer) |
| [`ussdRequest`](#dikciz_ussd_request) | [`dikciz_ussd_request`](#dikciz_ussd_request) |
| [`verifiedAction`](#dikciz_verified_action) | [`dikciz_verified_action`](#dikciz_verified_action) |
| [`vibrationControl`](#dikciz_vibration_control) | [`dikciz_vibration_control`](#dikciz_vibration_control) |
| [`waitFor`](#dikciz_wait_for) | [`dikciz_wait_for`](#dikciz_wait_for) |
| [`wake`](#dikciz_wake) | [`dikciz_wake`](#dikciz_wake) |
| [`widgetGet`](#dikciz_widget_get) | [`dikciz_widget_get`](#dikciz_widget_get) |
| [`widgetManage`](#dikciz_widget_manage) | [`dikciz_widget_manage`](#dikciz_widget_manage) |
| [`widgetMove`](#dikciz_widget_move) | [`dikciz_widget_move`](#dikciz_widget_move) |
| [`widgetResize`](#dikciz_widget_resize) | [`dikciz_widget_resize`](#dikciz_widget_resize) |
| [`wifiConnectionStart`](#dikciz_wifi_connection_start) | [`dikciz_wifi_connection_start`](#dikciz_wifi_connection_start) |
| [`wifiConnectionStatus`](#dikciz_wifi_connection_status) | [`dikciz_wifi_connection_status`](#dikciz_wifi_connection_status) |
| [`wifiConnectionStop`](#dikciz_wifi_connection_stop) | [`dikciz_wifi_connection_stop`](#dikciz_wifi_connection_stop) |
| [`wifiConnectionsList`](#dikciz_wifi_connections_list) | [`dikciz_wifi_connections_list`](#dikciz_wifi_connections_list) |
| [`wifiHotspotStart`](#dikciz_wifi_hotspot_start) | [`dikciz_wifi_hotspot_start`](#dikciz_wifi_hotspot_start) |
| [`wifiHotspotStatus`](#dikciz_wifi_hotspot_status) | [`dikciz_wifi_hotspot_status`](#dikciz_wifi_hotspot_status) |
| [`wifiHotspotStop`](#dikciz_wifi_hotspot_stop) | [`dikciz_wifi_hotspot_stop`](#dikciz_wifi_hotspot_stop) |
| [`wifiNetworksConfigure`](#dikciz_wifi_networks_configure) | [`dikciz_wifi_networks_configure`](#dikciz_wifi_networks_configure) |
| [`wifiScan`](#dikciz_wifi_scan) | [`dikciz_wifi_scan`](#dikciz_wifi_scan) |
| [`wifiScanResults`](#dikciz_wifi_scan_results) | [`dikciz_wifi_scan_results`](#dikciz_wifi_scan_results) |

## dikciz_accessibility_action

Run one supported action on a node from an unexpired accessibility snapshot.

Ordinary command: `accessibilityAction`. [Token scope definitions](token-permissions.md#accessibilityaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("accessibilityAction", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "accessibilityAction"}))`. Lua: set `request.type = "accessibilityAction"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | Node action from the snapshot. Copy and paste use the Android clipboard and require a focused node. {"enum": ["click", "longClick", "focus", "clearFocus", "scrollForward", "scrollBackward", "setText", "select", "copy", "paste"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `nodeId` | Yes | `string` | `Not declared` | Node ID from the same accessibility snapshot. {"maxLength": 128} |
| `snapshotId` | Yes | `string` | `Not declared` | Opaque snapshot ID returned by dikciz_accessibility_snapshot. {"maxLength": 36} |
| `text` | No | `string` | `Not declared` | Required only for setText. Omit for every other action. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "snapshotId": {
      "description": "Opaque snapshot ID returned by dikciz_accessibility_snapshot.",
      "type": "string",
      "maxLength": 36
    },
    "action": {
      "description": "Node action from the snapshot. Copy and paste use the Android clipboard and require a focused node.",
      "type": "string",
      "maxLength": 32,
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
      ]
    },
    "text": {
      "description": "Required only for setText. Omit for every other action.",
      "type": "string",
      "maxLength": 8192
    },
    "nodeId": {
      "description": "Node ID from the same accessibility snapshot.",
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "snapshotId",
    "nodeId",
    "action"
  ]
}
```

## dikciz_accessibility_gesture

Perform one accessibility gesture (tap, hold, doubleTap, swipe, twoFingerSwipe) against an unexpired accessibility snapshot. Explicit per-gesture selector grant only; ui.control does not include gestures. Requires the owner to have enabled Frecency in Android Accessibility settings and the phone-only second gate in Privileged settings; presence-gated like other input injection.

Ordinary command: `accessibilityGesture`. [Token scope definitions](token-permissions.md#accessibilitygesture). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("accessibilityGesture", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "accessibilityGesture"}))`. Lua: set `request.type = "accessibilityGesture"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `durationMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 10000} |
| `endX` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `endY` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `gesture` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["tap", "hold", "doubleTap", "swipe", "twoFingerSwipe"], "maxLength": 64} |
| `humanize` | No | `boolean` | `Not declared` | See the complete schema below. |
| `secondEndX` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `secondEndY` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `secondStartX` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `secondStartY` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `snapshotId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `startX` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `startY` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `targetHeight` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 100000} |
| `targetWidth` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 100000} |
| `x` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |
| `y` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 100000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "snapshotId": {
      "type": "string",
      "maxLength": 128
    },
    "secondEndX": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "secondEndY": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "gesture": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "tap",
        "hold",
        "doubleTap",
        "swipe",
        "twoFingerSwipe"
      ]
    },
    "endY": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "durationMilliseconds": {
      "maximum": 10000,
      "type": "integer",
      "minimum": 1
    },
    "endX": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "targetHeight": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 1
    },
    "secondStartY": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "secondStartX": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "x": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "y": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "humanize": {
      "type": "boolean"
    },
    "startY": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "startX": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "targetWidth": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 1
    }
  },
  "required": [
    "snapshotId",
    "gesture"
  ]
}
```

## dikciz_accessibility_global_action

Perform one accessibility global action (back, home, recents, notifications, quickSettings, lockScreen, takeScreenshot). Explicit per-action selector grant only; lockScreen and takeScreenshot are never in any bundle, and ui.control does not include global actions. takeScreenshot triggers the system screenshot only; no image is returned. Requires Android accessibility enable plus the phone-only second gate; presence-gated.

Ordinary command: `accessibilityGlobalAction`. [Token scope definitions](token-permissions.md#accessibilityglobalaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("accessibilityGlobalAction", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "accessibilityGlobalAction"}))`. Lua: set `request.type = "accessibilityGlobalAction"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["back", "home", "recents", "notifications", "quickSettings", "lockScreen", "takeScreenshot"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "back",
        "home",
        "recents",
        "notifications",
        "quickSettings",
        "lockScreen",
        "takeScreenshot"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_accessibility_snapshot

Read a bounded snapshot of the active Android accessibility tree. The owner must first enable Frecency cross-app automation in Android Accessibility settings.

Ordinary command: `accessibilitySnapshot`. [Token scope definitions](token-permissions.md#accessibilitysnapshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("accessibilitySnapshot", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "accessibilitySnapshot"}))`. Lua: set `request.type = "accessibilitySnapshot"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_activity_cancel

Request best-effort thread interruption of one running activity. Does not roll back completed effects or prove Android stopped work. Poll activityRead. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `activityCancel`. [Token scope definitions](token-permissions.md#activitycancel). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("activityCancel", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "activityCancel"}))`. Lua: set `request.type = "activityCancel"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `activityId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "activityId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "activityId"
  ]
}
```

## dikciz_activity_configure

Configure audit retention (retentionDays 1..90, maximumRecords 100..100000) and optionally rotate audit keys (new digest epoch; old chain keys retained for verification). Owner-only even for explicit-grant holders. Explicit command.activityConfigure grant only.

Ordinary command: `activityConfigure`. [Token scope definitions](token-permissions.md#activityconfigure). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("activityConfigure", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "activityConfigure"}))`. Lua: set `request.type = "activityConfigure"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `maximumRecords` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 100, "maximum": 100000} |
| `retentionDays` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 90} |
| `rotateAuditKeys` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "maximumRecords": {
      "maximum": 100000,
      "type": "integer",
      "minimum": 100
    },
    "rotateAuditKeys": {
      "default": false,
      "type": "boolean"
    },
    "retentionDays": {
      "maximum": 90,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_activity_read

Read persistent command metadata without arguments or payloads, joined with audit fields (argumentsDigest, digestEpoch, authorizedBy, parentActivityId, seq/prevHash/rowHash, auditKind) when available. Filters: actor, outcome, command, since/until epoch milliseconds, mutatingOnly. Denied attempts coalesce per minute window into chained summaries plus live aggregates flagged unfinalised. Every response carries the audit chain head and prune checkpoint; verifyChain=true verifies the returned page plus checkpoint continuity. Retention is configurable with activityConfigure (default 7 days / 10000 records). Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `activityRead`. [Token scope definitions](token-permissions.md#activityread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("activityRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "activityRead"}))`. Lua: set `request.type = "activityRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `actor` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `command` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `mutatingOnly` | No | `boolean` | `false` | See the complete schema below. |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `outcome` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 32} |
| `since` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0} |
| `until` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0} |
| `verifyChain` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "actor": {
      "type": "string",
      "maxLength": 80
    },
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "mutatingOnly": {
      "default": false,
      "type": "boolean"
    },
    "verifyChain": {
      "default": false,
      "type": "boolean"
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "until": {
      "type": "integer",
      "minimum": 0
    },
    "outcome": {
      "type": "string",
      "maxLength": 32
    },
    "command": {
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "since": {
      "type": "integer",
      "minimum": 0
    }
  },
  "required": []
}
```

## dikciz_add_widget

Place one new item in the first fitting free cells of pageId, or the selected page when omitted. For appGroup, pass components from dikciz_app_catalogue and an optional title. For html, packageId optionally instantiates a widget-library template from dikciz_launcher_catalogue (source, height mode and default span come from the template; title overrides its title). Returns the saved address and cell. Rejects locked or full pages without writing.

Ordinary command: `addWidget`. [Token scope definitions](token-permissions.md#addwidget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("addWidget", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "addWidget"}))`. Lua: set `request.type = "addWidget"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `components` | No | `array` | `Not declared` | Required for appGroup. Unique Android component strings from dikciz_app_catalogue, in display order. {"minItems": 1, "maxItems": 32} |
| `packageId` | No | `string` | `Not declared` | Widget-library template package ID from dikciz_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package. {"maxLength": 80} |
| `pageId` | No | `string` | `Not declared` | Stable Frecency page ID from dikciz_snapshot. {"maxLength": 256} |
| `title` | No | `string` | `Not declared` | Optional appGroup label. Omit it to use the default label. {"maxLength": 8192} |
| `widgetType` | Yes | `string` | `Not declared` | Item type to create: html, appGroup, or scriptDashboard. {"enum": ["html", "appGroup", "scriptDashboard"], "maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "components": {
      "minItems": 1,
      "maxItems": 32,
      "description": "Required for appGroup. Unique Android component strings from dikciz_app_catalogue, in display order.",
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 512
      }
    },
    "packageId": {
      "description": "Widget-library template package ID from dikciz_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package.",
      "type": "string",
      "maxLength": 80
    },
    "pageId": {
      "description": "Stable Frecency page ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "title": {
      "description": "Optional appGroup label. Omit it to use the default label.",
      "type": "string",
      "maxLength": 8192
    },
    "widgetType": {
      "description": "Item type to create: html, appGroup, or scriptDashboard.",
      "type": "string",
      "maxLength": 256,
      "enum": [
        "html",
        "appGroup",
        "scriptDashboard"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "widgetType"
  ]
}
```

## dikciz_agent_card_manage

Dismiss or snooze one of your own agent cards. Acting on a card (approve/decline) is the owner tap only and cannot be done through this tool.

Ordinary command: `agentCardManage`. [Token scope definitions](token-permissions.md#agentcardmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("agentCardManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "agentCardManage"}))`. Lua: set `request.type = "agentCardManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["dismiss", "snooze"]} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cardId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `snoozeMinutes` | No | `integer` | `60` | See the complete schema below. {"minimum": 1, "maximum": 10080} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cardId": {
      "type": "string",
      "maxLength": 64
    },
    "action": {
      "type": "string",
      "enum": [
        "dismiss",
        "snooze"
      ]
    },
    "snoozeMinutes": {
      "default": 60,
      "maximum": 10080,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "cardId"
  ]
}
```

## dikciz_agent_card_post

Post a structured proactive agent card to the home surface: kind briefing/alert/approval/status, priority low/normal/high/urgent, plain-text title/body, mandatory expiry, optional dedupeKey (re-posting updates your card; kind/actions and, for approvals, title/body cannot change on update), and at most 4 allowlisted actions (approve, decline, dismiss, snooze, openPage, launchApp, openUrl https, openMuse with museOpen authority). Cards are data, never HTML or arbitrary intents. Approval cards require approve+decline and only record the owner decision on the change feed; card actions require a real owner touch and cannot be tapped by automation. Subject to owner quiet hours, scoped priority cap and per-actor anti-spam rate limits. Explicit command.agentCardPost grant or agentCards.post.

Ordinary command: `agentCardPost`. [Token scope definitions](token-permissions.md#agentcardpost). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("agentCardPost", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "agentCardPost"}))`. Lua: set `request.type = "agentCardPost"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `actions` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 4} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `body` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 600} |
| `dedupeKey` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `expiresInMinutes` | No | `integer` | `1440` | See the complete schema below. {"minimum": 1, "maximum": 10080} |
| `kind` | No | `string` | `Not declared` | briefing, alert, approval or status. {"maxLength": 16} |
| `priority` | No | `string` | `Not declared` | low, normal (default), high or urgent. {"maxLength": 8} |
| `title` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 120} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "expiresInMinutes": {
      "default": 1440,
      "maximum": 10080,
      "type": "integer",
      "minimum": 1
    },
    "kind": {
      "description": "briefing, alert, approval or status.",
      "type": "string",
      "maxLength": 16
    },
    "dedupeKey": {
      "type": "string",
      "maxLength": 64
    },
    "priority": {
      "description": "low, normal (default), high or urgent.",
      "type": "string",
      "maxLength": 8
    },
    "title": {
      "type": "string",
      "maxLength": 120
    },
    "body": {
      "type": "string",
      "maxLength": 600
    },
    "actions": {
      "maxItems": 4,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "component": {
            "type": "string",
            "maxLength": 255
          },
          "kind": {
            "type": "string",
            "maxLength": 16
          },
          "actionId": {
            "type": "string",
            "maxLength": 32
          },
          "label": {
            "type": "string",
            "maxLength": 48
          },
          "pageId": {
            "type": "string",
            "maxLength": 64
          },
          "url": {
            "type": "string",
            "maxLength": 512
          },
          "snoozeMinutes": {
            "maximum": 10080,
            "type": "integer",
            "minimum": 1
          }
        },
        "required": [
          "actionId",
          "kind"
        ]
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "title"
  ]
}
```

## dikciz_agent_cards_list

List agent cards visible to this actor (scoped actors see only their own; owner sees all), priority-ordered, with state, expiry, visibility under quiet hours and resolution. includeResolved reports recently resolved cards.

Ordinary command: `agentCardsList`. [Token scope definitions](token-permissions.md#agentcardslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("agentCardsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "agentCardsList"}))`. Lua: set `request.type = "agentCardsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `includeResolved` | No | `boolean` | `Not declared` | See the complete schema below. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "includeResolved": {
      "type": "boolean"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_agent_cards_policy

Get or set the owner agent-card posting policy: quiet hours (device-local minutes), urgent during quiet hours, maximum active cards, per-actor hourly/daily post caps and the maximum priority scoped actors may post. A corrupt policy fails closed and is reported as policyCorrupt; set repairs it. Set is owner-only in the handler whatever grant is presented; policy is private state outside configuration, backup and sync.

Ordinary command: `agentCardsPolicy`. [Token scope definitions](token-permissions.md#agentcardspolicy). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("agentCardsPolicy", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "agentCardsPolicy"}))`. Lua: set `request.type = "agentCardsPolicy"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["get", "set"]} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `maximumActiveCards` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 100} |
| `maximumPostsPerDay` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 1440} |
| `maximumPostsPerHour` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 240} |
| `quietEndMinute` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1439} |
| `quietHoursEnabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `quietStartMinute` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1439} |
| `scopedMaximumPriority` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 8} |
| `urgentDuringQuietHours` | No | `boolean` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "scopedMaximumPriority": {
      "type": "string",
      "maxLength": 8
    },
    "quietEndMinute": {
      "maximum": 1439,
      "type": "integer",
      "minimum": 0
    },
    "maximumActiveCards": {
      "maximum": 100,
      "type": "integer",
      "minimum": 1
    },
    "quietStartMinute": {
      "maximum": 1439,
      "type": "integer",
      "minimum": 0
    },
    "maximumPostsPerDay": {
      "maximum": 1440,
      "type": "integer",
      "minimum": 1
    },
    "urgentDuringQuietHours": {
      "type": "boolean"
    },
    "action": {
      "type": "string",
      "enum": [
        "get",
        "set"
      ]
    },
    "quietHoursEnabled": {
      "type": "boolean"
    },
    "maximumPostsPerHour": {
      "maximum": 240,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_android_api_callback

Create a public SDK interface callback that records typed invocations for androidApiObjects. returns maps exact callback overload ids to constant return values; unspecified non-void callbacks are rejected. No scripts run on Binder threads. Register with a writable SDK call and unregister before releasing. Public non-final SDK callback classes use a generated subclass. Constructor defaults to new(); select an exact SDK constructor when arguments are needed.

Ordinary command: `androidApiCallback`. [Token scope definitions](token-permissions.md#androidapicallback). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("androidApiCallback", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "androidApiCallback"}))`. Lua: set `request.type = "androidApiCallback"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `arguments` | No | `array` | `Not declared` | Required ordered arguments, including explicit nulls. Use {objectRef:ID}, {className:SDK_CLASS}, {bytesBase64:BASE64}, {long:DECIMAL} or {arrayType:SDK_TYPE,values:[...]}. No inferred overloads or nested calls. {"maxItems": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `className` | Yes | `string` | `Not declared` | Exact public className from androidApiDiscover. {"maxLength": 256} |
| `constructor` | No | `string` | `Not declared` | Exact SDK constructor id, defaults to new(). {"maxLength": 2048} |
| `returns` | No | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "constructor": {
      "description": "Exact SDK constructor id, defaults to new().",
      "type": "string",
      "maxLength": 2048
    },
    "className": {
      "description": "Exact public className from androidApiDiscover.",
      "type": "string",
      "maxLength": 256
    },
    "returns": {
      "type": "object"
    },
    "arguments": {
      "maxItems": 64,
      "description": "Required ordered arguments, including explicit nulls. Use {objectRef:ID}, {className:SDK_CLASS}, {bytesBase64:BASE64}, {long:DECIMAL} or {arrayType:SDK_TYPE,values:[...]}. No inferred overloads or nested calls.",
      "type": "array",
      "items": {}
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "className"
  ]
}
```

## dikciz_android_api_discover

Discover pinned public Android SDK classes, exact signatures, permission annotations and runtime availability. No API is invoked. Omit className for a page of classes; supply it for members, including inherited overloads. Read-only callers see only approved read members. Unknown members default to write access. Discovery is a catalogue, not a claim that Android grants every permission or supports every hardware feature.

Ordinary command: `androidApiDiscover`. [Token scope definitions](token-permissions.md#androidapidiscover). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("androidApiDiscover", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "androidApiDiscover"}))`. Lua: set `request.type = "androidApiDiscover"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `className` | No | `string` | `Not declared` | Optional exact class, otherwise list classes. {"maxLength": 256} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `query` | No | `string` | `Not declared` | Case-insensitive literal class/member filter. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "query": {
      "description": "Case-insensitive literal class/member filter.",
      "type": "string",
      "maxLength": 256
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "className": {
      "description": "Optional exact class, otherwise list classes.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_android_api_invoke

Invoke a public SDK method, constructor or field read/set with writable access. Select an exact discovered member. Set a mutable field with set:NAME and one argument. Android permissions, roles, hardware and foreground restrictions still apply. Raw filesystem, private app storage, reflection and dynamic code APIs are excluded; use the dedicated protected file/shell APIs. Wrap long operations in jobStart. No automatic replay after process death.

Ordinary command: `androidApiInvoke`. [Token scope definitions](token-permissions.md#androidapiinvoke). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("androidApiInvoke", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "androidApiInvoke"}))`. Lua: set `request.type = "androidApiInvoke"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `arguments` | Yes | `array` | `Not declared` | Required ordered arguments, including explicit nulls. Use {objectRef:ID}, {className:SDK_CLASS}, {bytesBase64:BASE64}, {long:DECIMAL} or {arrayType:SDK_TYPE,values:[...]}. No inferred overloads or nested calls. {"maxItems": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `className` | Yes | `string` | `Not declared` | Exact public className from androidApiDiscover. {"maxLength": 256} |
| `idempotencyKey` | Yes | `string` | `Not declared` | Unique process-scoped key. Same payload returns its original result; changed payload fails. For durable submission use jobStart. {"maxLength": 80} |
| `member` | Yes | `string` | `Not declared` | Exact discovered overload id, including parameter types. Constructors use new(...); fields use field:NAME. {"maxLength": 2048} |
| `target` | No | `string` | `Not declared` | Omit for constructors and static members. Otherwise context, activity, service:NAME or an objectRef from a previous result. {"maxLength": 256} |
| `thread` | No | `string` | `Not declared` | auto, main or background. Auto follows SDK MainThread/UiThread annotations. {"maxLength": 16} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 300000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "idempotencyKey": {
      "description": "Unique process-scoped key. Same payload returns its original result; changed payload fails. For durable submission use jobStart.",
      "type": "string",
      "maxLength": 80
    },
    "member": {
      "description": "Exact discovered overload id, including parameter types. Constructors use new(...); fields use field:NAME.",
      "type": "string",
      "maxLength": 2048
    },
    "className": {
      "description": "Exact public className from androidApiDiscover.",
      "type": "string",
      "maxLength": 256
    },
    "arguments": {
      "maxItems": 64,
      "description": "Required ordered arguments, including explicit nulls. Use {objectRef:ID}, {className:SDK_CLASS}, {bytesBase64:BASE64}, {long:DECIMAL} or {arrayType:SDK_TYPE,values:[...]}. No inferred overloads or nested calls.",
      "type": "array",
      "items": {}
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 300000,
      "type": "integer",
      "minimum": 1
    },
    "thread": {
      "description": "auto, main or background. Auto follows SDK MainThread/UiThread annotations.",
      "type": "string",
      "maxLength": 16
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "target": {
      "description": "Omit for constructors and static members. Otherwise context, activity, service:NAME or an objectRef from a previous result.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "className",
    "member",
    "arguments",
    "idempotencyKey"
  ]
}
```

## dikciz_android_api_objects

Read one page of process-owned SDK object handles, indexed array/list/map/text contents or callback events for objectRef. Poll using afterSequence. Handles and callback events do not survive process restart. Callbacks never execute commands automatically.

Ordinary command: `androidApiObjects`. [Token scope definitions](token-permissions.md#androidapiobjects). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("androidApiObjects", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "androidApiObjects"}))`. Lua: set `request.type = "androidApiObjects"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `afterSequence` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 9007199254740991} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `objectRef` | No | `string` | `Not declared` | Optional callback handle. {"maxLength": 256} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "afterSequence": {
      "maximum": 9007199254740991,
      "type": "integer",
      "minimum": 0
    },
    "objectRef": {
      "description": "Optional callback handle.",
      "type": "string",
      "maxLength": 256
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_android_api_read

Invoke one explicitly approved SDK read operation. Always rejects mutating or unaudited members with read_only_violation before resolving arguments or invoking Android, even outside read-only conversations. Discover the exact member and parameter list first. Permission annotations are advisory; Android remains authoritative.

Ordinary command: `androidApiRead`. [Token scope definitions](token-permissions.md#androidapiread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("androidApiRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "androidApiRead"}))`. Lua: set `request.type = "androidApiRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `arguments` | Yes | `array` | `Not declared` | Required ordered arguments, including explicit nulls. Use {objectRef:ID}, {className:SDK_CLASS}, {bytesBase64:BASE64}, {long:DECIMAL} or {arrayType:SDK_TYPE,values:[...]}. No inferred overloads or nested calls. {"maxItems": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `className` | Yes | `string` | `Not declared` | Exact public className from androidApiDiscover. {"maxLength": 256} |
| `member` | Yes | `string` | `Not declared` | Exact discovered overload id, including parameter types. Constructors use new(...); fields use field:NAME. {"maxLength": 2048} |
| `target` | No | `string` | `Not declared` | Omit for constructors and static members. Otherwise context, activity, service:NAME or an objectRef from a previous result. {"maxLength": 256} |
| `thread` | No | `string` | `Not declared` | auto, main or background. Auto follows SDK MainThread/UiThread annotations. {"maxLength": 16} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 300000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "member": {
      "description": "Exact discovered overload id, including parameter types. Constructors use new(...); fields use field:NAME.",
      "type": "string",
      "maxLength": 2048
    },
    "className": {
      "description": "Exact public className from androidApiDiscover.",
      "type": "string",
      "maxLength": 256
    },
    "arguments": {
      "maxItems": 64,
      "description": "Required ordered arguments, including explicit nulls. Use {objectRef:ID}, {className:SDK_CLASS}, {bytesBase64:BASE64}, {long:DECIMAL} or {arrayType:SDK_TYPE,values:[...]}. No inferred overloads or nested calls.",
      "type": "array",
      "items": {}
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 300000,
      "type": "integer",
      "minimum": 1
    },
    "thread": {
      "description": "auto, main or background. Auto follows SDK MainThread/UiThread annotations.",
      "type": "string",
      "maxLength": 16
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "target": {
      "description": "Omit for constructors and static members. Otherwise context, activity, service:NAME or an objectRef from a previous result.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "className",
    "member",
    "arguments"
  ]
}
```

## dikciz_android_api_release

Release one SDK object handle. close=true explicitly calls AutoCloseable.close when supported. Unregister listeners and stop hardware sessions through their SDK cleanup methods before release. Release does not pretend to undo Android side effects.

Ordinary command: `androidApiRelease`. [Token scope definitions](token-permissions.md#androidapirelease). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("androidApiRelease", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "androidApiRelease"}))`. Lua: set `request.type = "androidApiRelease"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `close` | No | `boolean` | `false` | See the complete schema below. |
| `objectRef` | Yes | `string` | `Not declared` | Object handle. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "objectRef": {
      "description": "Object handle.",
      "type": "string",
      "maxLength": 256
    },
    "close": {
      "default": false,
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "objectRef"
  ]
}
```

## dikciz_apk_install

Submit one readable standalone APK, up to 512 MiB, to Android PackageInstaller. Android may require unknown-source access and confirmation. Poll dikciz_apk_install_status for the actual outcome.

Ordinary command: `apkInstall`. [Token scope definitions](token-permissions.md#apkinstall). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("apkInstall", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "apkInstall"}))`. Lua: set `request.type = "apkInstall"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |
| `sha256` | No | `string` | `Not declared` | Optional expected SHA-256 of the complete APK, exactly 64 hex digits. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    },
    "sha256": {
      "description": "Optional expected SHA-256 of the complete APK, exactly 64 hex digits.",
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "path"
  ]
}
```

## dikciz_apk_install_cancel

Abandon a still-cancellable Frecency-owned APK installation session, including staging and pending confirmation. Returns cancellationAccepted=false when terminal or too late. Poll apkInstallStatus for the actual outcome. Never uninstalls an installed package.

Ordinary command: `apkInstallCancel`. [Token scope definitions](token-permissions.md#apkinstallcancel). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("apkInstallCancel", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "apkInstallCancel"}))`. Lua: set `request.type = "apkInstallCancel"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `sessionId` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "sessionId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "sessionId"
  ]
}
```

## dikciz_apk_install_set

Install one base APK followed by its split APKs in one Android PackageInstaller transaction. apks contains 1..32 unique files, at most 512 MiB each and 1 GiB total; optional SHA-256 is checked while staging. The first file must be a base APK. Android validates split names, signatures, versions and compatibility at commit and retains owner confirmation. Poll apkInstallStatus for actual outcome; queued is not installed.

Ordinary command: `apkInstallSet`. [Token scope definitions](token-permissions.md#apkinstallset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("apkInstallSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "apkInstallSet"}))`. Lua: set `request.type = "apkInstallSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `apks` | Yes | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "apks": {
      "minItems": 1,
      "maxItems": 32,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "path": {
            "minLength": 1,
            "type": "string",
            "maxLength": 4096
          },
          "sha256": {
            "minLength": 1,
            "type": "string",
            "maxLength": 64
          }
        },
        "required": [
          "path"
        ]
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "apks"
  ]
}
```

## dikciz_apk_install_status

Read the actual Android outcome for one installation submitted by Frecency. Submission or pending confirmation is not successful installation.

Ordinary command: `apkInstallStatus`. [Token scope definitions](token-permissions.md#apkinstallstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("apkInstallStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "apkInstallStatus"}))`. Lua: set `request.type = "apkInstallStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `sessionId` | Yes | `integer` | `Not declared` | Install session ID returned by dikciz_apk_install. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "sessionId": {
      "description": "Install session ID returned by dikciz_apk_install.",
      "type": "integer"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "sessionId"
  ]
}
```

## dikciz_app_action

Run one app action on a launchable component: launch, addShortcut, appInfo, uninstall, or forceStop. Force stop needs root and reports root_unavailable otherwise. Uninstall hands off to Android, which asks for its own confirmation.

Ordinary command: `appAction`. [Token scope definitions](token-permissions.md#appaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appAction", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appAction"}))`. Lua: set `request.type = "appAction"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | One of launch, addShortcut, appInfo, uninstall, forceStop. {"enum": ["launch", "addShortcut", "appInfo", "uninstall", "forceStop"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `component` | Yes | `string` | `Not declared` | Flattened Android component from dikciz_app_catalogue, such as com.example/com.example.MainActivity. {"maxLength": 512} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "component": {
      "description": "Flattened Android component from dikciz_app_catalogue, such as com.example/com.example.MainActivity.",
      "type": "string",
      "maxLength": 512
    },
    "action": {
      "description": "One of launch, addShortcut, appInfo, uninstall, forceStop.",
      "type": "string",
      "maxLength": 32,
      "enum": [
        "launch",
        "addShortcut",
        "appInfo",
        "uninstall",
        "forceStop"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "component"
  ]
}
```

## dikciz_app_catalogue

List the launcher app catalogue with stable semantic IDs, human labels, package names, and components, plus the supported app actions. Optional query filters on label and package name; with usage authority, query matches rank by text-match quality then frecency. offset/limit page the result (follow nextOffset while hasMore); entryCount is the full match count. sort is label (default), foreground (descending foregroundMilliseconds over windowDays, default 7; falls back to label order with null values when usage access is missing) or frecency (pins first in config order, then model score with frecencyScore per entry, excluded packages removed; needs explicit command.appCatalogue.sort.frecency, command.appCatalogue, or apps.read.v3; non-owner scores are rounded to two decimals). Hidden apps are excluded unless includeHidden is true, which needs frecency/hidden authority (apps.read.v3, launcher.read.v3, launcher.edit.v4, command.frecencyGet, command.appCatalogue or command.configGet); entries then carry hidden flags. Hide is presentation, not access control.

Ordinary command: `appCatalogue`. [Token scope definitions](token-permissions.md#appcatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appCatalogue", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appCatalogue"}))`. Lua: set `request.type = "appCatalogue"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `includeHidden` | No | `boolean` | `Not declared` | Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"minimum": 1, "maximum": 512} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"minimum": 0, "maximum": 100000} |
| `query` | No | `string` | `Not declared` | Case-insensitive filter matched against the app label and its package name. {"maxLength": 256} |
| `sort` | No | `string` | `Not declared` | Sort order: label (default), foreground (descending foregroundMilliseconds) or frecency (model score; T3 grant required). {"enum": ["label", "foreground", "frecency"], "maxLength": 32} |
| `windowDays` | No | `integer` | `7` | Foreground-usage window in days. Defaults to 7. {"minimum": 1, "maximum": 90} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "includeHidden": {
      "description": "Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied.",
      "type": "boolean"
    },
    "query": {
      "description": "Case-insensitive filter matched against the app label and its package name.",
      "type": "string",
      "maxLength": 256
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "type": "integer",
      "minimum": 1
    },
    "sort": {
      "description": "Sort order: label (default), foreground (descending foregroundMilliseconds) or frecency (model score; T3 grant required).",
      "type": "string",
      "maxLength": 32,
      "enum": [
        "label",
        "foreground",
        "frecency"
      ]
    },
    "windowDays": {
      "default": 7,
      "description": "Foreground-usage window in days. Defaults to 7.",
      "maximum": 90,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_app_icon

Read a launchable activity icon as a bounded PNG. Use a component from appCatalogue. sizePixels defaults to 64 and accepts 16 through 128. Works through the shared HTML and network command API.

Ordinary command: `appIcon`. [Token scope definitions](token-permissions.md#appicon). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appIcon", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appIcon"}))`. Lua: set `request.type = "appIcon"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `component` | Yes | `string` | `Not declared` | Exact launchable component from appCatalogue. {"maxLength": 512} |
| `sizePixels` | No | `integer` | `64` | See the complete schema below. {"minimum": 16, "maximum": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "component": {
      "description": "Exact launchable component from appCatalogue.",
      "type": "string",
      "maxLength": 512
    },
    "sizePixels": {
      "default": 64,
      "maximum": 128,
      "type": "integer",
      "minimum": 16
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "component"
  ]
}
```

## dikciz_app_shortcuts

Launcher shortcut catalogue via LauncherApps. Requires Frecency to be the default launcher (shortcut-host permission); when not held the blocker is reported and no partial data returns. Hidden apps are excluded without hidden authority. Labels are app-supplied text, bounded, never markup. Explicit command.appShortcuts grant or apps.read.v4.

Ordinary command: `appShortcuts`. [Token scope definitions](token-permissions.md#appshortcuts). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appShortcuts", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appShortcuts"}))`. Lua: set `request.type = "appShortcuts"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `packageName` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `query` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "query": {
      "type": "string",
      "maxLength": 128
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_app_state_machine_activate

Owner-only activation administration for one app state machine: activate pins the exact revision, deactivate removes the pin, resetRunState clears its cursor and run records. Explicit grants are inert for scoped tokens and scripts.

Ordinary command: `appStateMachineActivate`. [Token scope definitions](token-permissions.md#appstatemachineactivate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachineActivate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachineActivate"}))`. Lua: set `request.type = "appStateMachineActivate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["activate", "deactivate", "resetRunState"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedRevision` | No | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "activate",
        "deactivate",
        "resetRunState"
      ]
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "action"
  ]
}
```

## dikciz_app_state_machine_advance

Advance one owner-activated app state machine: derive from the journal, and if an action-bearing transition is pending, execute its allowlisted action verified through the full pipeline under your actor, then move the cursor past its event. No pending transition is an idempotent no-op. dryRun reports the pending plan without acting. Needs explicit command.appStateMachineAdvance plus the inner action and detection grants.

Ordinary command: `appStateMachineAdvance`. [Token scope definitions](token-permissions.md#appstatemachineadvance). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachineAdvance", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachineAdvance"}))`. Lua: set `request.type = "appStateMachineAdvance"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dryRun` | No | `boolean` | `false` | Plan only; execute nothing. |
| `expectedRevision` | No | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |
| `idempotencyKey` | No | `string` | `Not declared` | Caller idempotency key: replaying the same key with the same arguments returns the recorded run instead of re-executing; the same key with different arguments conflicts. {"maxLength": 80} |
| `inputs` | No | `object` | `Not declared` | Typed input values by declared name; substituted into action request text fields only. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dryRun": {
      "default": false,
      "description": "Plan only; execute nothing.",
      "type": "boolean"
    },
    "inputs": {
      "description": "Typed input values by declared name; substituted into action request text fields only.",
      "type": "object"
    },
    "idempotencyKey": {
      "description": "Caller idempotency key: replaying the same key with the same arguments returns the recorded run instead of re-executing; the same key with different arguments conflicts.",
      "type": "string",
      "maxLength": 80
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_app_state_machine_delete

Delete one app state machine definition with expectedRevision CAS. Explicit command.appStateMachineDelete grant only.

Ordinary command: `appStateMachineDelete`. [Token scope definitions](token-permissions.md#appstatemachinedelete). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachineDelete", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachineDelete"}))`. Lua: set `request.type = "appStateMachineDelete"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedRevision` | Yes | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "expectedRevision"
  ]
}
```

## dikciz_app_state_machine_read

Read one app state machine definition with revision and activation state. Needs playbooks.read or the explicit command.appStateMachineRead grant.

Ordinary command: `appStateMachineRead`. [Token scope definitions](token-permissions.md#appstatemachineread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachineRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachineRead"}))`. Lua: set `request.type = "appStateMachineRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_app_state_machine_save

Save one app state machine definition with expectedRevision CAS. Saving never activates. Explicit command.appStateMachineSave grant only.

Ordinary command: `appStateMachineSave`. [Token scope definitions](token-permissions.md#appstatemachinesave). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachineSave", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachineSave"}))`. Lua: set `request.type = "appStateMachineSave"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `document` | Yes | `object` | `Not declared` | Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs. |
| `expectedRevision` | Yes | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "document": {
      "description": "Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs.",
      "type": "object"
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "document",
    "expectedRevision"
  ]
}
```

## dikciz_app_state_machine_status

Derive one app state machine's current state by replaying durable journal events from its cursor: passive transitions apply, the first action-bearing transition is reported pending (never executed unattended), and live state detection is reported alongside. Pure read; idempotent. Needs playbooks.read or the explicit command.appStateMachineStatus grant. Works in safe mode.

Ordinary command: `appStateMachineStatus`. [Token scope definitions](token-permissions.md#appstatemachinestatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachineStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachineStatus"}))`. Lua: set `request.type = "appStateMachineStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_app_state_machine_validate

Dry-run validate an app state machine document (or a stored id): per-app package, event transitions, closed action allowlist, reachability. Writes nothing. Needs playbooks.read or the explicit command.appStateMachineValidate grant. Works in safe mode.

Ordinary command: `appStateMachineValidate`. [Token scope definitions](token-permissions.md#appstatemachinevalidate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachineValidate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachineValidate"}))`. Lua: set `request.type = "appStateMachineValidate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `document` | No | `object` | `Not declared` | Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs. |
| `id` | No | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "document": {
      "description": "Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs.",
      "type": "object"
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_app_state_machines_list

List per-app state machine definitions with package, states, revision and activation state. Needs playbooks.read or the explicit command.appStateMachinesList grant. Works in safe mode.

Ordinary command: `appStateMachinesList`. [Token scope definitions](token-permissions.md#appstatemachineslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appStateMachinesList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appStateMachinesList"}))`. Lua: set `request.type = "appStateMachinesList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_appearance_get

Read appearance by scope: widgetDefault (default widget style), background (launcher background), themeFile (one theme document by themeId; explicit command.appearanceGet grant only, never bundle authority). launcher.read.v5 for the first two scopes.

Ordinary command: `appearanceGet`. [Token scope definitions](token-permissions.md#appearanceget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appearanceGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appearanceGet"}))`. Lua: set `request.type = "appearanceGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `scope` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["widgetDefault", "background", "themeFile"], "maxLength": 64} |
| `themeId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "scope": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "widgetDefault",
        "background",
        "themeFile"
      ]
    },
    "themeId": {
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "scope"
  ]
}
```

## dikciz_appearance_set

Write appearance by scope: widgetDefault or background (launcher.edit.v6). document is the style/background object; clear=true resets background to none or the widget default style to factory. scope=themeFile is refused: theme-file write has no undo pre-image this tranche. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `appearanceSet`. [Token scope definitions](token-permissions.md#appearanceset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("appearanceSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "appearanceSet"}))`. Lua: set `request.type = "appearanceSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `clear` | No | `boolean` | `Not declared` | See the complete schema below. |
| `document` | No | `object` | `Not declared` | Style or background document. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `scope` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["widgetDefault", "background", "themeFile"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "scope": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "widgetDefault",
        "background",
        "themeFile"
      ]
    },
    "document": {
      "description": "Style or background document.",
      "type": "object"
    },
    "clear": {
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "scope"
  ]
}
```

## dikciz_assistant_library

Discover owner and bundled skills, agents and rules. list returns metadata. loadSkill uses an exact enabled skill name and returns its Markdown, directory and revision. read uses a relative path for exact UTF-8 files. Instructions are read fresh by external agent sessions and cannot raise tool permissions.

Ordinary command: `assistantLibrary`. [Token scope definitions](token-permissions.md#assistantlibrary). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("assistantLibrary", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "assistantLibrary"}))`. Lua: set `request.type = "assistantLibrary"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["list", "inspect", "read", "loadSkill"]} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `name` | No | `string` | `Not declared` | Exact skill name. Required for loadSkill. {"maxLength": 64} |
| `path` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "type": "string",
      "maxLength": 1024
    },
    "name": {
      "description": "Exact skill name. Required for loadSkill.",
      "type": "string",
      "maxLength": 64
    },
    "action": {
      "type": "string",
      "enum": [
        "list",
        "inspect",
        "read",
        "loadSkill"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_assistant_library_manage

Atomically save, enable, disable or delete one assistant instruction. Requires expectedRevision from assistantLibrary read; empty string means create only. save requires text; setEnabled requires enabled. Disabling renames to .disabled. Delete preserves support files. Bundled instructions are immutable; copy to an owner path to customize. Rule and skill catalogs are read fresh by external agent sessions. Instructions cannot elevate permissions.

Ordinary command: `assistantLibraryManage`. [Token scope definitions](token-permissions.md#assistantlibrarymanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("assistantLibraryManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "assistantLibraryManage"}))`. Lua: set `request.type = "assistantLibraryManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["save", "setEnabled", "delete"]} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `enabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `expectedRevision` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `path` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |
| `text` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 65536} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "type": "string",
      "maxLength": 1024
    },
    "action": {
      "type": "string",
      "enum": [
        "save",
        "setEnabled",
        "delete"
      ]
    },
    "text": {
      "type": "string",
      "maxLength": 65536
    },
    "expectedRevision": {
      "type": "string",
      "maxLength": 64
    },
    "enabled": {
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "path",
    "expectedRevision"
  ]
}
```

## dikciz_assistant_library_validate

Validate a candidate UTF-8 skill, agent or rule without saving it. Supply a relative assistant path and full text. Validation does not grant permission or run instructions.

Ordinary command: `assistantLibraryValidate`. [Token scope definitions](token-permissions.md#assistantlibraryvalidate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("assistantLibraryValidate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "assistantLibraryValidate"}))`. Lua: set `request.type = "assistantLibraryValidate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `path` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |
| `text` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 65536} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "type": "string",
      "maxLength": 1024
    },
    "text": {
      "type": "string",
      "maxLength": 65536
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "path",
    "text"
  ]
}
```

## dikciz_audio_devices

List Android audio input and output devices, sample rates and channel counts.

Ordinary command: `audioDevices`. [Token scope definitions](token-permissions.md#audiodevices). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("audioDevices", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "audioDevices"}))`. Lua: set `request.type = "audioDevices"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_audio_playback

Manage one process-owned local audio playback session. play prepares asynchronously; poll status for playing/completed/failed. Supports pause/resume, seek, volume and stop, owner-selected output, audio focus and a maximum lifetime. Sessions do not survive process death. Does not play URLs or bypass Android routing/focus restrictions.

Ordinary command: `audioPlayback`. [Token scope definitions](token-permissions.md#audioplayback). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("audioPlayback", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "audioPlayback"}))`. Lua: set `request.type = "audioPlayback"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["play", "status", "pause", "resume", "seek", "volume", "stop"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `loop` | No | `boolean` | `false` | See the complete schema below. |
| `maximumDurationMilliseconds` | No | `integer` | `3600000` | See the complete schema below. {"minimum": 1, "maximum": 86400000} |
| `outputDeviceId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `path` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 4096} |
| `positionMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 86400000} |
| `sessionId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `volumePercent` | No | `integer` | `100` | See the complete schema below. {"minimum": 0, "maximum": 100} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "type": "string",
      "maxLength": 4096
    },
    "outputDeviceId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "loop": {
      "default": false,
      "type": "boolean"
    },
    "maximumDurationMilliseconds": {
      "default": 3600000,
      "maximum": 86400000,
      "type": "integer",
      "minimum": 1
    },
    "action": {
      "type": "string",
      "enum": [
        "play",
        "status",
        "pause",
        "resume",
        "seek",
        "volume",
        "stop"
      ],
      "maxLength": 16
    },
    "volumePercent": {
      "default": 100,
      "maximum": 100,
      "type": "integer",
      "minimum": 0
    },
    "sessionId": {
      "type": "string",
      "maxLength": 36
    },
    "positionMilliseconds": {
      "maximum": 86400000,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_automation_dispatch

Run the same typed action array used by an HTML widget or Lua script. Action fields: dikciz://docs/guides/actions-state; Accessibility actions and humanized gestures: dikciz://docs/guides/actions-ui.

Ordinary command: `automationDispatch`. [Token scope definitions](token-permissions.md#automationdispatch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationDispatch", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationDispatch"}))`. Lua: set `request.type = "automationDispatch"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `actions` | Yes | `array` | `Not declared` | Non-empty typed action array shared by Lua and HTML widgets. |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `sourceWidgetAddress` | Yes | `string` | `Not declared` | Stable source HTML widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "actions": {
      "description": "Non-empty typed action array shared by Lua and HTML widgets.",
      "type": "array"
    },
    "sourceWidgetAddress": {
      "description": "Stable source HTML widget address in 1H2V-widget-id form.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "sourceWidgetAddress",
    "actions"
  ]
}
```

## dikciz_automation_history

Browse persistent causal automation metadata with seven-day/20000-record retention. Exact optional kind/name/outcome/traceId/recordId filters; newest first, limit/offset pagination. Links event to handler and command via traceId and parentId. No request arguments or payloads. Payload retention is separate. History starts at installation; it is not an audit of every Android action.

Ordinary command: `automationHistory`. [Token scope definitions](token-permissions.md#automationhistory). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationHistory", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationHistory"}))`. Lua: set `request.type = "automationHistory"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `kind` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `name` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `outcome` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `recordId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `traceId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "traceId": {
      "type": "string",
      "maxLength": 36
    },
    "recordId": {
      "type": "string",
      "maxLength": 36
    },
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "kind": {
      "type": "string",
      "maxLength": 160
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "name": {
      "type": "string",
      "maxLength": 160
    },
    "outcome": {
      "type": "string",
      "maxLength": 160
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_automation_history_event

Read a retained event payload by automationHistory event recordId. This grant discloses all event sources; current Android source permissions are rechecked. Expired, omitted or restarted journal payloads fail explicitly.

Ordinary command: `automationHistoryEvent`. [Token scope definitions](token-permissions.md#automationhistoryevent). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationHistoryEvent", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationHistoryEvent"}))`. Lua: set `request.type = "automationHistoryEvent"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `recordId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "recordId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "recordId"
  ]
}
```

## dikciz_automation_rule_delete

Delete one saved visual rule, its Lua script and owned subscription. In-flight work may finish. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `automationRuleDelete`. [Token scope definitions](token-permissions.md#automationruledelete). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationRuleDelete", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationRuleDelete"}))`. Lua: set `request.type = "automationRuleDelete"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_automation_rule_preview

Compile a visual rule into Lua and simulate it with the optional sample payload. Returns proposed commands without touching Android. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `automationRulePreview`. [Token scope definitions](token-permissions.md#automationrulepreview). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationRulePreview", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationRulePreview"}))`. Lua: set `request.type = "automationRulePreview"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `rule` | Yes | `object` | `Not declared` | See the complete schema below. |
| `sample` | No | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "rule": {
      "additionalProperties": false,
      "type": "object",
      "required": [
        "title",
        "event",
        "commands"
      ],
      "properties": {
        "sensorType": {
          "maximum": 2147483647,
          "description": "Required for event=sensor. Android sensor type, not inventory ID.",
          "type": "integer",
          "minimum": 1
        },
        "conditionOperator": {
          "default": "always",
          "type": "string",
          "maxLength": 16,
          "enum": [
            "always",
            "eq",
            "gt",
            "gte",
            "lt",
            "lte",
            "ne"
          ]
        },
        "alarmIntervalMilliseconds": {
          "default": 60000,
          "maximum": 86400000,
          "type": "integer",
          "minimum": 1000
        },
        "conditionValue": {
          "oneOf": [
            {
              "type": "number"
            },
            {
              "type": "string",
              "maxLength": 120
            },
            {
              "type": "boolean"
            }
          ]
        },
        "id": {
          "description": "Omit to create. Existing visual rule ID to update.",
          "type": "string",
          "maxLength": 80
        },
        "customEventName": {
          "description": "Required for event=custom.",
          "type": "string",
          "maxLength": 128
        },
        "title": {
          "minLength": 1,
          "type": "string",
          "maxLength": 120
        },
        "event": {
          "type": "string",
          "maxLength": 32,
          "enum": [
            "custom",
            "time",
            "battery",
            "charging",
            "alarm",
            "location",
            "sensor",
            "connectivity",
            "screen",
            "userPresent",
            "packageChanged",
            "interruptionFilter",
            "bluetoothState",
            "ringerMode",
            "powerSaveMode",
            "nightMode",
            "profileChanged",
            "contextModeChanged",
            "notificationPosted",
            "notificationRemoved"
          ]
        },
        "enabled": {
          "default": false,
          "type": "boolean"
        },
        "minimumIntervalMilliseconds": {
          "default": 60000,
          "maximum": 86400000,
          "type": "integer",
          "minimum": 1000
        },
        "conditionField": {
          "description": "One top-level event payload key. Required unless conditionOperator=always.",
          "type": "string",
          "maxLength": 64
        },
        "commands": {
          "minItems": 1,
          "maxItems": 8,
          "type": "array",
          "items": {
            "oneOf": [
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "modeId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "contextModeActivate",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "durationMilliseconds": {
                    "maximum": 604800000,
                    "type": "integer",
                    "minimum": 1000
                  },
                  "action": {
                    "type": "string",
                    "maxLength": 16,
                    "enum": [
                      "dismiss",
                      "snooze"
                    ]
                  },
                  "type": {
                    "const": "notificationManage",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "action"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "profileId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "profileSwitch",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "profileId"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "pageId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "selectPage",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "pageId"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "text": {
                    "type": "string",
                    "maxLength": 2000
                  },
                  "type": {
                    "const": "speechSpeak",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "text"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "themeId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "themeApply",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "themeId"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "durationMilliseconds": {
                    "maximum": 5000,
                    "description": "On only: automatically request torch off after this duration, independent of WebView timers.",
                    "type": "integer",
                    "minimum": 1
                  },
                  "cameraId": {
                    "description": "Flash-capable camera ID; status defaults to all flash cameras.",
                    "type": "string",
                    "maxLength": 128
                  },
                  "action": {
                    "description": "status, on or off.",
                    "type": "string",
                    "maxLength": 16
                  },
                  "timeoutMilliseconds": {
                    "default": 1000,
                    "maximum": 5000,
                    "description": "Status callback wait only.",
                    "type": "integer",
                    "minimum": 1
                  },
                  "type": {
                    "const": "torchControl",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "action"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "durationMilliseconds": {
                    "default": 250,
                    "maximum": 10000,
                    "type": "integer",
                    "minimum": 1
                  },
                  "amplitudes": {
                    "minItems": 1,
                    "maxItems": 64,
                    "type": "array",
                    "items": {
                      "maximum": 255,
                      "type": "integer",
                      "minimum": -1
                    }
                  },
                  "amplitude": {
                    "default": -1,
                    "maximum": 255,
                    "type": "integer",
                    "minimum": -1
                  },
                  "effect": {
                    "description": "click, doubleClick, heavyClick or tick. Android may use its predefined fallback.",
                    "type": "string",
                    "maxLength": 16
                  },
                  "action": {
                    "description": "status, vibrate, waveform, effect or cancel.",
                    "type": "string",
                    "maxLength": 16
                  },
                  "timingsMilliseconds": {
                    "minItems": 1,
                    "maxItems": 64,
                    "type": "array",
                    "items": {
                      "maximum": 10000,
                      "type": "integer",
                      "minimum": 0
                    }
                  },
                  "type": {
                    "const": "vibrationControl",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "action"
                ]
              }
            ]
          }
        }
      }
    },
    "sample": {
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "rule"
  ]
}
```

## dikciz_automation_rule_save

Validate and save a visual automation rule, Lua source and least-source-capability subscription. Disabled by default. Explicit enabled=true activates future events after reload. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `automationRuleSave`. [Token scope definitions](token-permissions.md#automationrulesave). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationRuleSave", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationRuleSave"}))`. Lua: set `request.type = "automationRuleSave"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `rule` | Yes | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "rule": {
      "additionalProperties": false,
      "type": "object",
      "required": [
        "title",
        "event",
        "commands"
      ],
      "properties": {
        "sensorType": {
          "maximum": 2147483647,
          "description": "Required for event=sensor. Android sensor type, not inventory ID.",
          "type": "integer",
          "minimum": 1
        },
        "conditionOperator": {
          "default": "always",
          "type": "string",
          "maxLength": 16,
          "enum": [
            "always",
            "eq",
            "gt",
            "gte",
            "lt",
            "lte",
            "ne"
          ]
        },
        "alarmIntervalMilliseconds": {
          "default": 60000,
          "maximum": 86400000,
          "type": "integer",
          "minimum": 1000
        },
        "conditionValue": {
          "oneOf": [
            {
              "type": "number"
            },
            {
              "type": "string",
              "maxLength": 120
            },
            {
              "type": "boolean"
            }
          ]
        },
        "id": {
          "description": "Omit to create. Existing visual rule ID to update.",
          "type": "string",
          "maxLength": 80
        },
        "customEventName": {
          "description": "Required for event=custom.",
          "type": "string",
          "maxLength": 128
        },
        "title": {
          "minLength": 1,
          "type": "string",
          "maxLength": 120
        },
        "event": {
          "type": "string",
          "maxLength": 32,
          "enum": [
            "custom",
            "time",
            "battery",
            "charging",
            "alarm",
            "location",
            "sensor",
            "connectivity",
            "screen",
            "userPresent",
            "packageChanged",
            "interruptionFilter",
            "bluetoothState",
            "ringerMode",
            "powerSaveMode",
            "nightMode",
            "profileChanged",
            "contextModeChanged",
            "notificationPosted",
            "notificationRemoved"
          ]
        },
        "enabled": {
          "default": false,
          "type": "boolean"
        },
        "minimumIntervalMilliseconds": {
          "default": 60000,
          "maximum": 86400000,
          "type": "integer",
          "minimum": 1000
        },
        "conditionField": {
          "description": "One top-level event payload key. Required unless conditionOperator=always.",
          "type": "string",
          "maxLength": 64
        },
        "commands": {
          "minItems": 1,
          "maxItems": 8,
          "type": "array",
          "items": {
            "oneOf": [
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "modeId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "contextModeActivate",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "durationMilliseconds": {
                    "maximum": 604800000,
                    "type": "integer",
                    "minimum": 1000
                  },
                  "action": {
                    "type": "string",
                    "maxLength": 16,
                    "enum": [
                      "dismiss",
                      "snooze"
                    ]
                  },
                  "type": {
                    "const": "notificationManage",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "action"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "profileId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "profileSwitch",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "profileId"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "pageId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "selectPage",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "pageId"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "text": {
                    "type": "string",
                    "maxLength": 2000
                  },
                  "type": {
                    "const": "speechSpeak",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "text"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "themeId": {
                    "type": "string",
                    "maxLength": 80
                  },
                  "type": {
                    "const": "themeApply",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "themeId"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "durationMilliseconds": {
                    "maximum": 5000,
                    "description": "On only: automatically request torch off after this duration, independent of WebView timers.",
                    "type": "integer",
                    "minimum": 1
                  },
                  "cameraId": {
                    "description": "Flash-capable camera ID; status defaults to all flash cameras.",
                    "type": "string",
                    "maxLength": 128
                  },
                  "action": {
                    "description": "status, on or off.",
                    "type": "string",
                    "maxLength": 16
                  },
                  "timeoutMilliseconds": {
                    "default": 1000,
                    "maximum": 5000,
                    "description": "Status callback wait only.",
                    "type": "integer",
                    "minimum": 1
                  },
                  "type": {
                    "const": "torchControl",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "action"
                ]
              },
              {
                "additionalProperties": false,
                "type": "object",
                "properties": {
                  "durationMilliseconds": {
                    "default": 250,
                    "maximum": 10000,
                    "type": "integer",
                    "minimum": 1
                  },
                  "amplitudes": {
                    "minItems": 1,
                    "maxItems": 64,
                    "type": "array",
                    "items": {
                      "maximum": 255,
                      "type": "integer",
                      "minimum": -1
                    }
                  },
                  "amplitude": {
                    "default": -1,
                    "maximum": 255,
                    "type": "integer",
                    "minimum": -1
                  },
                  "effect": {
                    "description": "click, doubleClick, heavyClick or tick. Android may use its predefined fallback.",
                    "type": "string",
                    "maxLength": 16
                  },
                  "action": {
                    "description": "status, vibrate, waveform, effect or cancel.",
                    "type": "string",
                    "maxLength": 16
                  },
                  "timingsMilliseconds": {
                    "minItems": 1,
                    "maxItems": 64,
                    "type": "array",
                    "items": {
                      "maximum": 10000,
                      "type": "integer",
                      "minimum": 0
                    }
                  },
                  "type": {
                    "const": "vibrationControl",
                    "type": "string",
                    "maxLength": 64
                  }
                },
                "required": [
                  "type",
                  "action"
                ]
              }
            ]
          }
        }
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "rule"
  ]
}
```

## dikciz_automation_rules_list

List saved visual rule definitions. Lua remains editable through the script editor.

Ordinary command: `automationRulesList`. [Token scope definitions](token-permissions.md#automationruleslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationRulesList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationRulesList"}))`. Lua: set `request.type = "automationRulesList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_automation_service_sync

Re-evaluate the current automation policy and ask the private Android service to reload its public configuration.

Ordinary command: `automationServiceSync`. [Token scope definitions](token-permissions.md#automationservicesync). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationServiceSync", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationServiceSync"}))`. Lua: set `request.type = "automationServiceSync"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_automation_simulate

Simulate current Lua/JavaScript source, scriptId or appId against event {type,payload,source?,timestampMilliseconds?,coalescingKey?} or recorded event recordId. Exactly one source target required. Never executes intercepted commands or returned actions and never saves state. Optional ordered replies [{type,result}] supply fake command results. Returns captured commands, action kinds, sourceRevision and outcome. A sample is untrusted data; replay uses current source, not historical source. This grant can read recorded event payloads from all sources subject to current Android permissions.

Ordinary command: `automationSimulate`. [Token scope definitions](token-permissions.md#automationsimulate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationSimulate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationSimulate"}))`. Lua: set `request.type = "automationSimulate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `appId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `event` | No | `object` | `Not declared` | See the complete schema below. |
| `language` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["lua", "javascript"]} |
| `recordId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `replies` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 100} |
| `scriptId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `source` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 65536} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "recordId": {
      "type": "string",
      "maxLength": 36
    },
    "scriptId": {
      "type": "string",
      "maxLength": 160
    },
    "replies": {
      "maxItems": 100,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "required": [
          "type",
          "result"
        ],
        "properties": {
          "result": {
            "type": "object"
          },
          "type": {
            "type": "string",
            "maxLength": 160
          }
        }
      }
    },
    "appId": {
      "type": "string",
      "maxLength": 160
    },
    "language": {
      "type": "string",
      "enum": [
        "lua",
        "javascript"
      ]
    },
    "source": {
      "type": "string",
      "maxLength": 65536
    },
    "event": {
      "additionalProperties": false,
      "type": "object",
      "required": [
        "type"
      ],
      "properties": {
        "payload": {
          "type": "object"
        },
        "source": {
          "type": "string",
          "maxLength": 160
        },
        "coalescingKey": {
          "type": "string",
          "maxLength": 160
        },
        "type": {
          "type": "string",
          "maxLength": 160
        },
        "timestampMilliseconds": {
          "maximum": 9007199254740991,
          "type": "integer",
          "minimum": 0
        }
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_automation_status

Read typed automation capabilities, event requirements, available sensors, and relevant Android access state.

Ordinary command: `automationStatus`. [Token scope definitions](token-permissions.md#automationstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationStatus"}))`. Lua: set `request.type = "automationStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_automation_trigger

Queue one fixed manual event for an enabled configured script with a matching policy and subscription.

Ordinary command: `automationTrigger`. [Token scope definitions](token-permissions.md#automationtrigger). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("automationTrigger", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "automationTrigger"}))`. Lua: set `request.type = "automationTrigger"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `scriptId` | Yes | `string` | `Not declared` | Stable configured Frecency script ID with a manual subscription. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "scriptId": {
      "description": "Stable configured Frecency script ID with a manual subscription.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "scriptId"
  ]
}
```

## dikciz_backup_create

Create an AES-GCM encrypted portable home, widget-state, Lua, custom-app files/state/runtime and assistant skills/rules/agents snapshot. Passphrase required. Remote credentials and control ports always remain outside backups. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `backupCreate`. [Token scope definitions](token-permissions.md#backupcreate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("backupCreate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "backupCreate"}))`. Lua: set `request.type = "backupCreate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `passphrase` | Yes | `string` | `Not declared` | Backup encryption passphrase. Never log or put it in prompts. {"minLength": 12, "maxLength": 1024} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "passphrase": {
      "minLength": 12,
      "description": "Backup encryption passphrase. Never log or put it in prompts.",
      "type": "string",
      "maxLength": 1024
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "passphrase"
  ]
}
```

## dikciz_backup_preview

Decrypt and validate an archive into protected staging without replacing current state. Returns counts, previewId and sha256 for explicit restore confirmation. Preview expires after 15 minutes. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `backupPreview`. [Token scope definitions](token-permissions.md#backuppreview). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("backupPreview", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "backupPreview"}))`. Lua: set `request.type = "backupPreview"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `passphrase` | Yes | `string` | `Not declared` | Backup encryption passphrase. Never log or put it in prompts. {"minLength": 12, "maxLength": 1024} |
| `path` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 4096} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "type": "string",
      "maxLength": 4096
    },
    "passphrase": {
      "minLength": 12,
      "description": "Backup encryption passphrase. Never log or put it in prompts.",
      "type": "string",
      "maxLength": 1024
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "path",
    "passphrase"
  ]
}
```

## dikciz_backup_restore

Replace home from a validated preview, with rollback recovery and an undo-journal entry for the previous configuration document (partial scope: assets and custom-app runtime are not in the undo pre-image; owner allowWithoutUndo proceeds when the pre-image exceeds the journal cap). A legacy chat section in an older archive is ignored. Requires previewId, exact sha256 and confirm=true. Future automation remains disabled unless activateAutomation=true. Imported pending or claimed app timers always require review; active alerts and native sessions are not resumed. Remote auth and ports remain.

Ordinary command: `backupRestore`. [Token scope definitions](token-permissions.md#backuprestore). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("backupRestore", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "backupRestore"}))`. Lua: set `request.type = "backupRestore"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `activateAutomation` | No | `boolean` | `false` | See the complete schema below. |
| `allowWithoutUndo` | No | `boolean` | `false` | See the complete schema below. |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirm` | Yes | `boolean` | `false` | See the complete schema below. |
| `previewId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `sha256` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "default": false,
      "type": "boolean"
    },
    "sha256": {
      "type": "string",
      "maxLength": 64
    },
    "activateAutomation": {
      "default": false,
      "type": "boolean"
    },
    "allowWithoutUndo": {
      "default": false,
      "type": "boolean"
    },
    "previewId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "previewId",
    "sha256",
    "confirm"
  ]
}
```

## dikciz_backups_list

List encrypted archive paths and metadata without reading contents. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `backupsList`. [Token scope definitions](token-permissions.md#backupslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("backupsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "backupsList"}))`. Lua: set `request.type = "backupsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_bluetooth_devices

List paired Bluetooth devices with actual bond state. Does not scan, pair or connect.

Ordinary command: `bluetoothDevices`. [Token scope definitions](token-permissions.md#bluetoothdevices). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("bluetoothDevices", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "bluetoothDevices"}))`. Lua: set `request.type = "bluetoothDevices"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_bluetooth_exchange

Connect one RFCOMM service, optionally write bytes, then read one bounded chunk and close. Requires a device address and service UUID. Secure pairing/encryption defaults on. The deadline closes the owned socket. Errors can follow partial external writes; do not retry automatically.

Ordinary command: `bluetoothExchange`. [Token scope definitions](token-permissions.md#bluetoothexchange). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("bluetoothExchange", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "bluetoothExchange"}))`. Lua: set `request.type = "bluetoothExchange"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `address` | Yes | `string` | `Not declared` | Explicit Bluetooth MAC address. {"maxLength": 17} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dataBase64` | No | `string` | `Not declared` | Optional Base64 output, at most 65536 decoded bytes. {"maxLength": 87384} |
| `readBytes` | No | `integer` | `4096` | See the complete schema below. {"minimum": 0, "maximum": 65536} |
| `secure` | No | `boolean` | `true` | See the complete schema below. |
| `serviceUuid` | Yes | `string` | `Not declared` | Canonical service UUID. {"maxLength": 36} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "address": {
      "description": "Explicit Bluetooth MAC address.",
      "type": "string",
      "maxLength": 17
    },
    "dataBase64": {
      "description": "Optional Base64 output, at most 65536 decoded bytes.",
      "type": "string",
      "maxLength": 87384
    },
    "readBytes": {
      "default": 4096,
      "maximum": 65536,
      "type": "integer",
      "minimum": 0
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "secure": {
      "default": true,
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "serviceUuid": {
      "description": "Canonical service UUID.",
      "type": "string",
      "maxLength": 36
    }
  },
  "required": [
    "address",
    "serviceUuid"
  ]
}
```

## dikciz_bluetooth_gatt

Connect a selected BLE peer for paginated GATT discovery, characteristic/descriptor read/write or bounded notification observation. Uses an owned connection with a deadline, then disconnects/closes. UUID ambiguity requires discovered instance IDs. Writes may have partial effects. Owner Bluetooth access and peripheral security still apply.

Ordinary command: `bluetoothGatt`. [Token scope definitions](token-permissions.md#bluetoothgatt). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("bluetoothGatt", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "bluetoothGatt"}))`. Lua: set `request.type = "bluetoothGatt"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | discover, read, write, readDescriptor, writeDescriptor or observe. {"enum": ["discover", "read", "write", "readDescriptor", "writeDescriptor", "observe"], "maxLength": 32} |
| `address` | Yes | `string` | `Not declared` | Explicit Bluetooth MAC address. {"maxLength": 17} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `characteristicInstanceId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 65535} |
| `characteristicUuid` | No | `string` | `Not declared` | Canonical characteristic UUID. {"maxLength": 36} |
| `dataBase64` | No | `string` | `Not declared` | Base64 output, at most 512 decoded bytes. {"maxLength": 684} |
| `descriptorUuid` | No | `string` | `Not declared` | Canonical descriptor UUID. {"maxLength": 36} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `maximumEvents` | No | `integer` | `1` | See the complete schema below. {"minimum": 1, "maximum": 100} |
| `mtu` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 23, "maximum": 517} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `serviceInstanceId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 65535} |
| `serviceUuid` | No | `string` | `Not declared` | Canonical service UUID. {"maxLength": 36} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |
| `writeType` | No | `string` | `Not declared` | Characteristic writes: default, noResponse or signed. {"maxLength": 16} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "address": {
      "description": "Explicit Bluetooth MAC address.",
      "type": "string",
      "maxLength": 17
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "serviceInstanceId": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 0
    },
    "characteristicUuid": {
      "description": "Canonical characteristic UUID.",
      "type": "string",
      "maxLength": 36
    },
    "descriptorUuid": {
      "description": "Canonical descriptor UUID.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "mtu": {
      "maximum": 517,
      "type": "integer",
      "minimum": 23
    },
    "writeType": {
      "description": "Characteristic writes: default, noResponse or signed.",
      "type": "string",
      "maxLength": 16
    },
    "maximumEvents": {
      "default": 1,
      "maximum": 100,
      "type": "integer",
      "minimum": 1
    },
    "dataBase64": {
      "description": "Base64 output, at most 512 decoded bytes.",
      "type": "string",
      "maxLength": 684
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "action": {
      "description": "discover, read, write, readDescriptor, writeDescriptor or observe.",
      "type": "string",
      "maxLength": 32,
      "enum": [
        "discover",
        "read",
        "write",
        "readDescriptor",
        "writeDescriptor",
        "observe"
      ]
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "characteristicInstanceId": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 0
    },
    "serviceUuid": {
      "description": "Canonical service UUID.",
      "type": "string",
      "maxLength": 36
    }
  },
  "required": [
    "action",
    "address"
  ]
}
```

## dikciz_bluetooth_pair

Ask Android to start pairing with a selected Bluetooth address. Owner PIN/confirmation may be required. submitted is not paired; inspect bluetoothDevices for the final bond.

Ordinary command: `bluetoothPair`. [Token scope definitions](token-permissions.md#bluetoothpair). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("bluetoothPair", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "bluetoothPair"}))`. Lua: set `request.type = "bluetoothPair"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `address` | Yes | `string` | `Not declared` | Explicit Bluetooth MAC address. {"maxLength": 17} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "address": {
      "description": "Explicit Bluetooth MAC address.",
      "type": "string",
      "maxLength": 17
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "address"
  ]
}
```

## dikciz_bluetooth_scan

Observe nearby BLE or classic devices during a bounded scan window. Requires Android Bluetooth access, plus location on older Android. Returns actual observed address/name/type/bond/RSSI metadata. Stops only its own scan.

Ordinary command: `bluetoothScan`. [Token scope definitions](token-permissions.md#bluetoothscan). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("bluetoothScan", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "bluetoothScan"}))`. Lua: set `request.type = "bluetoothScan"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `durationMilliseconds` | No | `integer` | `5000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |
| `maximumDevices` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `mode` | No | `string` | `Not declared` | ble (default) or classic. {"enum": ["ble", "classic"], "maxLength": 16} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mode": {
      "description": "ble (default) or classic.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "ble",
        "classic"
      ]
    },
    "durationMilliseconds": {
      "default": 5000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "maximumDevices": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_bridges_get

Read bridge enablement, allowlists, destinations, dormant-holder suspension and inbound counters. Owner-only and non-delegable: explicit command.bridgesGet grants are inert. Secrets are never returned (presence and rotation time only). Works in safe mode.

Ordinary command: `bridgesGet`. [Token scope definitions](token-permissions.md#bridgesget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("bridgesGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "bridgesGet"}))`. Lua: set `request.type = "bridgesGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_bridges_update

Update bridge allowlists/destinations (owner only, sensitive admin). Enabling or disabling a bridge, Tasker secret rotation, dormant-holder reaffirmation and corrupt-state reset are phone-only enrolment acts and are refused for owner tokens and jobs. patch fields: termux{enabled,allowedRoots}, tasker{enabled,inboundEnabled,allowedTasks,rotateSecret,revokePluginMappings}, muse{enabled}, share{enabled,destinations,autoForwardTextDestinationId}, reaffirmHolders (bridge:holder ids), reset. Optional expectedRevision CAS from bridgesGet. Enabling bumps the dormant-grant epoch: pre-existing scoped/script holders are suspended until reaffirmed on the phone.

Ordinary command: `bridgesUpdate`. [Token scope definitions](token-permissions.md#bridgesupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("bridgesUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "bridgesUpdate"}))`. Lua: set `request.type = "bridgesUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `fieldClass` | No | `string` | `Not declared` | Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only. {"maxLength": 16} |
| `patch` | Yes | `object` | `Not declared` | Bridge patch document; unknown fields are rejected. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "description": "Bridge patch document; unknown fields are rejected.",
      "type": "object"
    },
    "expectedRevision": {
      "type": "string",
      "maxLength": 128
    },
    "fieldClass": {
      "description": "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only.",
      "type": "string",
      "maxLength": 16
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_call_audio

Read cellular call-audio capability status or request record/speak. Ordinary Android installations return call_audio_unsupported for capture and injection. Microphone and device speech are separate operations.

Ordinary command: `callAudio`. [Token scope definitions](token-permissions.md#callaudio). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("callAudio", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "callAudio"}))`. Lua: set `request.type = "callAudio"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | status, record or speak. {"enum": ["status", "record", "speak"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `text` | No | `string` | `Not declared` | Requested call speech. {"maxLength": 2000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "description": "status, record or speak.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "status",
        "record",
        "speak"
      ]
    },
    "text": {
      "description": "Requested call speech.",
      "type": "string",
      "maxLength": 2000
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_call_control

Native phone operations: state, place, answer or end. Place requires recipient. Android may restrict operations by role or privilege. accepted never claims a connected call.

Ordinary command: `callControl`. [Token scope definitions](token-permissions.md#callcontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("callControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "callControl"}))`. Lua: set `request.type = "callControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | state, place, answer or end. {"enum": ["state", "place", "answer", "end"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `recipient` | No | `string` | `Not declared` | Dialable number for place only. Common formatting separators are normalized. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "recipient": {
      "description": "Dialable number for place only. Common formatting separators are normalized.",
      "type": "string",
      "maxLength": 64
    },
    "action": {
      "description": "state, place, answer or end.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "state",
        "place",
        "answer",
        "end"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_camera_capabilities

Read JPEG and recorder sizes, camera frame-rate ranges, digital zoom, exposure range/EV step, sensor orientation and autofocus modes for one camera.

Ordinary command: `cameraCapabilities`. [Token scope definitions](token-permissions.md#cameracapabilities). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("cameraCapabilities", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "cameraCapabilities"}))`. Lua: set `request.type = "cameraCapabilities"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cameraId` | Yes | `string` | `Not declared` | Camera ID from cameraList. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cameraId": {
      "description": "Camera ID from cameraList.",
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "cameraId"
  ]
}
```

## dikciz_camera_capture

Capture a JPEG with optional quality, orientation, sensor crop zoom, exposure compensation and autofocus controls. Returns written image path and completed Android frame metadata. Read cameraCapabilities first. Android camera access and foreground restrictions apply.

Ordinary command: `cameraCapture`. [Token scope definitions](token-permissions.md#cameracapture). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("cameraCapture", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "cameraCapture"}))`. Lua: set `request.type = "cameraCapture"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `autofocusMode` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 5} |
| `cameraId` | No | `string` | `Not declared` | Camera ID from cameraList; defaults to the first camera. {"maxLength": 128} |
| `exposureCompensation` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": -1000, "maximum": 1000} |
| `jpegOrientation` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 270} |
| `jpegQuality` | No | `integer` | `95` | See the complete schema below. {"minimum": 1, "maximum": 100} |
| `maxDimension` | No | `integer` | `1280` | See the complete schema below. {"minimum": 320, "maximum": 4096} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |
| `zoomPercent` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 100, "maximum": 10000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "zoomPercent": {
      "maximum": 10000,
      "type": "integer",
      "minimum": 100
    },
    "exposureCompensation": {
      "maximum": 1000,
      "type": "integer",
      "minimum": -1000
    },
    "jpegOrientation": {
      "maximum": 270,
      "type": "integer",
      "minimum": 0
    },
    "jpegQuality": {
      "default": 95,
      "maximum": 100,
      "type": "integer",
      "minimum": 1
    },
    "autofocusMode": {
      "maximum": 5,
      "type": "integer",
      "minimum": 0
    },
    "cameraId": {
      "description": "Camera ID from cameraList; defaults to the first camera.",
      "type": "string",
      "maxLength": 128
    },
    "maxDimension": {
      "default": 1280,
      "maximum": 4096,
      "type": "integer",
      "minimum": 320
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_camera_list

List Android camera IDs and lens directions without starting capture.

Ordinary command: `cameraList`. [Token scope definitions](token-permissions.md#cameralist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("cameraList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "cameraList"}))`. Lua: set `request.type = "cameraList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_camera_video_record

Record bounded foreground camera H.264 MP4, optionally with microphone AAC. Returns only after finalization and Android metadata inspection. Shares camera/microphone ownership; incomplete files are removed. No background service or preview. Use jobStart for reconnectable results.

Ordinary command: `cameraVideoRecord`. [Token scope definitions](token-permissions.md#cameravideorecord). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("cameraVideoRecord", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "cameraVideoRecord"}))`. Lua: set `request.type = "cameraVideoRecord"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `bitRate` | No | `integer` | `4000000` | See the complete schema below. {"minimum": 500000, "maximum": 20000000} |
| `cameraId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `durationMilliseconds` | No | `integer` | `3000` | See the complete schema below. {"minimum": 1000, "maximum": 120000} |
| `frameRate` | No | `integer` | `30` | See the complete schema below. {"minimum": 5, "maximum": 60} |
| `maxDimension` | No | `integer` | `1280` | See the complete schema below. {"minimum": 320, "maximum": 1920} |
| `orientation` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 270} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 300000} |
| `withAudio` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "withAudio": {
      "default": false,
      "type": "boolean"
    },
    "durationMilliseconds": {
      "default": 3000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1000
    },
    "frameRate": {
      "default": 30,
      "maximum": 60,
      "type": "integer",
      "minimum": 5
    },
    "orientation": {
      "default": 0,
      "maximum": 270,
      "type": "integer",
      "minimum": 0
    },
    "cameraId": {
      "type": "string",
      "maxLength": 128
    },
    "bitRate": {
      "default": 4000000,
      "maximum": 20000000,
      "type": "integer",
      "minimum": 500000
    },
    "maxDimension": {
      "default": 1280,
      "maximum": 1920,
      "type": "integer",
      "minimum": 320
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 300000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_capabilities

Discover what this build can do, what is blocked and by what, and what the caller may use: build identity, caller grants, feature registry with state/blockedBy/tools, and (owner only) transports, device access, bridges, limits and audit chain head. Scoped callers receive a fail-closed allowlisted view: only their own caller block, features whose tools they can call, and blockers for those features. Explicit command.capabilities grant only; not a base tool.

Ordinary command: `capabilities`. [Token scope definitions](token-permissions.md#capabilities). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("capabilities", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "capabilities"}))`. Lua: set `request.type = "capabilities"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_chrome_get

Read the native chrome configuration: dockMode (static, recents or frecency), dockCount, pageIndicatorMode (auto, compact, overlay, autoHide or hidden), the ordered chromeShortcuts mini-shortcut row, and usageAccessAvailable for the recents/frecency dock. Returns configuration only, never the dock app list or usage data.

Ordinary command: `chromeGet`. [Token scope definitions](token-permissions.md#chromeget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("chromeGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "chromeGet"}))`. Lua: set `request.type = "chromeGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_chrome_set

Partially update the native chrome configuration; at least one field is required and omitted fields keep their values. dockMode static hides the native dock row (page dock widgets only), recents shows most recently foregrounded apps, frecency ranks by frequency plus recency; both need Android usage access and exclude Frecency itself. dockCount is 1 to 8. pageIndicatorMode auto is the full rail, compact shrinks it in layout, overlay floats it over the page, autoHide (default) floats it over the page taking no layout space and fades it after page changes, hidden removes it. Both axes use the same mode; a rail appears only when its axis has at least two pages. chromeShortcuts replaces the whole bottom mini-shortcut row (0 to 8 entries; empty hides the row unless page indicators are also hidden, in which case one launcher-control pill stays as a touch path to settings): each entry is {kind:app, component, label?} with a component from dikciz_app_catalogue, or {kind:action, action:appDrawer|pageSearch|assistant|launcherControl, label?}. Saved under launcher.chrome; builds before 0.40.0 preserve but ignore it. Blocked in safe mode.

Ordinary command: `chromeSet`. [Token scope definitions](token-permissions.md#chromeset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("chromeSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "chromeSet"}))`. Lua: set `request.type = "chromeSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `chromeShortcuts` | No | `array` | `Not declared` | Ordered mini-shortcuts replacing the bottom chrome row. Each item is an object: {kind:app, component, label?} or {kind:action, action:appDrawer\|pageSearch\|assistant\|launcherControl, label?}. {"minItems": 0, "maxItems": 8} |
| `dockCount` | No | `integer` | `Not declared` | Dock entries to show, 1 to 8. {"minimum": 1, "maximum": 8} |
| `dockMode` | No | `string` | `Not declared` | Dock row mode: static, recents or frecency. {"maxLength": 32} |
| `pageIndicatorMode` | No | `string` | `Not declared` | Page indicator mode: auto, compact, overlay, autoHide or hidden. {"maxLength": 32} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "pageIndicatorMode": {
      "description": "Page indicator mode: auto, compact, overlay, autoHide or hidden.",
      "type": "string",
      "maxLength": 32
    },
    "chromeShortcuts": {
      "minItems": 0,
      "maxItems": 8,
      "description": "Ordered mini-shortcuts replacing the bottom chrome row. Each item is an object: {kind:app, component, label?} or {kind:action, action:appDrawer|pageSearch|assistant|launcherControl, label?}.",
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "component": {
            "description": "Launchable component for kind app, from dikciz_app_catalogue.",
            "type": "string"
          },
          "kind": {
            "description": "app or action.",
            "type": "string"
          },
          "action": {
            "description": "Built-in action for kind action: appDrawer, pageSearch, assistant or launcherControl.",
            "type": "string"
          },
          "label": {
            "description": "Optional accessible label override.",
            "type": "string"
          }
        },
        "required": [
          "kind"
        ]
      }
    },
    "dockMode": {
      "description": "Dock row mode: static, recents or frecency.",
      "type": "string",
      "maxLength": 32
    },
    "dockCount": {
      "description": "Dock entries to show, 1 to 8.",
      "maximum": 8,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_clipboard_get

Read clipboard text while Android permits the calling app to access it. Background restrictions return available=false.

Ordinary command: `clipboardGet`. [Token scope definitions](token-permissions.md#clipboardget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("clipboardGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "clipboardGet"}))`. Lua: set `request.type = "clipboardGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_clipboard_set

Set plain clipboard text through ClipboardManager.

Ordinary command: `clipboardSet`. [Token scope definitions](token-permissions.md#clipboardset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("clipboardSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "clipboardSet"}))`. Lua: set `request.type = "clipboardSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `text` | Yes | `string` | `Not declared` | Plain text, including an empty string. {"maxLength": 4096} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "text": {
      "description": "Plain text, including an empty string.",
      "type": "string",
      "maxLength": 4096
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "text"
  ]
}
```

## dikciz_config_diff

Diff configuration documents by stable ID (pages/widgets/scripts/automation matched by ID, so moves read as moves). from defaults to current; fromRevision resolves a retained undo pre-image; to defaults to current. fromRevision resolves only pre-images visible to the caller (own entries, or any for the owner); another actor's pre-image reads as not-found. An invalid to document returns valid=false with the validation error instead of throwing. Script/HTML sources diff as hash+line counts unless includeSource and the caller is owner or holds configGet. Explicit command.configDiff grant only; never part of launcher.read.

Ordinary command: `configDiff`. [Token scope definitions](token-permissions.md#configdiff). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configDiff", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configDiff"}))`. Lua: set `request.type = "configDiff"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `from` | No | `object` | `Not declared` | See the complete schema below. |
| `fromRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `includeSource` | No | `boolean` | `false` | See the complete schema below. |
| `to` | No | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "includeSource": {
      "default": false,
      "type": "boolean"
    },
    "from": {
      "type": "object"
    },
    "to": {
      "type": "object"
    },
    "fromRevision": {
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_config_get

Read the complete validated Frecency configuration document with its structural configRevision and configFullRevision.

Ordinary command: `configGet`. [Token scope definitions](token-permissions.md#configget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configGet"}))`. Lua: set `request.type = "configGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_config_replace

Validate, journal, atomically save, and reload a complete Frecency configuration document. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision is a CAS guard against concurrent edits; allowWithoutUndo (owner only) proceeds when the undo pre-image exceeds the journal cap.

Ordinary command: `configReplace`. [Token scope definitions](token-permissions.md#configreplace). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configReplace", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configReplace"}))`. Lua: set `request.type = "configReplace"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `allowWithoutUndo` | No | `boolean` | `Not declared` | Owner only: proceed even when the undo pre-image exceeds the journal cap. |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `config` | Yes | `object` | `Not declared` | Complete Frecency configuration document. |
| `expectedCurrentRevision` | No | `string` | `Not declared` | Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "expectedCurrentRevision": {
      "description": "Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict.",
      "type": "string",
      "maxLength": 80
    },
    "allowWithoutUndo": {
      "description": "Owner only: proceed even when the undo pre-image exceeds the journal cap.",
      "type": "boolean"
    },
    "config": {
      "description": "Complete Frecency configuration document.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "config"
  ]
}
```

## dikciz_config_reset

Restore the bundled Frecency configuration while retaining permitted unknown root namespaces. The previous configuration is kept in the undo journal. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace.

Ordinary command: `reset`. [Token scope definitions](token-permissions.md#reset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("reset", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "reset"}))`. Lua: set `request.type = "reset"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `allowWithoutUndo` | No | `boolean` | `Not declared` | Owner only: proceed even when the undo pre-image exceeds the journal cap. |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `expectedCurrentRevision` | No | `string` | `Not declared` | Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "expectedCurrentRevision": {
      "description": "Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict.",
      "type": "string",
      "maxLength": 80
    },
    "allowWithoutUndo": {
      "description": "Owner only: proceed even when the undo pre-image exceeds the journal cap.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_config_seed

Validate, journal, atomically save, and reload a complete Frecency configuration document before scripted launcher use. Optional expectedCurrentRevision CAS and owner allowWithoutUndo as in configReplace.

Ordinary command: `configSeed`. [Token scope definitions](token-permissions.md#configseed). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configSeed", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configSeed"}))`. Lua: set `request.type = "configSeed"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `allowWithoutUndo` | No | `boolean` | `Not declared` | Owner only: proceed even when the undo pre-image exceeds the journal cap. |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `config` | Yes | `object` | `Not declared` | Complete Frecency configuration document. |
| `expectedCurrentRevision` | No | `string` | `Not declared` | Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "expectedCurrentRevision": {
      "description": "Optional CAS guard: structural configRevision the caller last read. Mismatch fails with revision_conflict.",
      "type": "string",
      "maxLength": 80
    },
    "allowWithoutUndo": {
      "description": "Owner only: proceed even when the undo pre-image exceeds the journal cap.",
      "type": "boolean"
    },
    "config": {
      "description": "Complete Frecency configuration document.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "config"
  ]
}
```

## dikciz_config_sync_apply

Apply the remote sync bundle: verify manifest sha256 and staged archive revision, mandatory CAS on expectedLocalRevision and expectedRemoteRevision, confirm=true, then restore with rollback and undo journal. Destination auth/ports/private state are preserved; synced executable config arrives inactive unless activateAutomation=true from the owner. Diverged local state refuses unless force=true from the owner. Explicit grant only.

Ordinary command: `configSyncApply`. [Token scope definitions](token-permissions.md#configsyncapply). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configSyncApply", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configSyncApply"}))`. Lua: set `request.type = "configSyncApply"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `activateAutomation` | No | `boolean` | `Not declared` | See the complete schema below. |
| `allowWithoutUndo` | No | `boolean` | `Not declared` | See the complete schema below. |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirm` | Yes | `boolean` | `Not declared` | See the complete schema below. |
| `expectedLocalRevision` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `expectedRemoteRevision` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `force` | No | `boolean` | `Not declared` | See the complete schema below. |
| `passphrase` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "type": "boolean"
    },
    "expectedLocalRevision": {
      "type": "string",
      "maxLength": 128
    },
    "activateAutomation": {
      "type": "boolean"
    },
    "allowWithoutUndo": {
      "type": "boolean"
    },
    "expectedRemoteRevision": {
      "type": "string",
      "maxLength": 128
    },
    "passphrase": {
      "type": "string",
      "maxLength": 1024
    },
    "force": {
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "expectedLocalRevision",
    "expectedRemoteRevision",
    "confirm"
  ]
}
```

## dikciz_config_sync_publish

Publish the current configuration as an encrypted sync bundle plus versioned manifest to the owner-configured target. Mandatory CAS: expectedLocalRevision and expectedRemoteRevision ("none" when no remote manifest exists) from configSyncStatus. Diverged remote state refuses unless force=true from the owner. Bundle is written before the manifest; retention prunes older sync bundles only. Explicit grant only.

Ordinary command: `configSyncPublish`. [Token scope definitions](token-permissions.md#configsyncpublish). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configSyncPublish", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configSyncPublish"}))`. Lua: set `request.type = "configSyncPublish"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedLocalRevision` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `expectedRemoteRevision` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `force` | No | `boolean` | `Not declared` | See the complete schema below. |
| `passphrase` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "expectedLocalRevision": {
      "type": "string",
      "maxLength": 128
    },
    "expectedRemoteRevision": {
      "type": "string",
      "maxLength": 128
    },
    "passphrase": {
      "type": "string",
      "maxLength": 1024
    },
    "force": {
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "expectedLocalRevision",
    "expectedRemoteRevision"
  ]
}
```

## dikciz_config_sync_status

Config sync state: local archive revision (structural configuration plus archived files/app installs), base revision (last published/applied), remote manifest revision/device when readable, and relationship (in_sync, ahead, behind, diverged, unknown_base, no_remote). No automatic merge exists; diverged is a conflict to resolve by publishing or applying with force.

Ordinary command: `configSyncStatus`. [Token scope definitions](token-permissions.md#configsyncstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configSyncStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configSyncStatus"}))`. Lua: set `request.type = "configSyncStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_config_validate

Dry-run the strict configuration parse and validation used by configReplace, without saving, rendering or activating anything. Returns valid with page/widget/script counts, or a configuration_invalid error. Works in safe mode and while storage access blocks the saved configuration.

Ordinary command: `configValidate`. [Token scope definitions](token-permissions.md#configvalidate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("configValidate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "configValidate"}))`. Lua: set `request.type = "configValidate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `config` | Yes | `object` | `Not declared` | Complete Frecency configuration document. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "config": {
      "description": "Complete Frecency configuration document.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "config"
  ]
}
```

## dikciz_content_batch

Apply at most 32 validated writes atomically within one Android provider. Earlier create results may supply allowlisted foreign-key back references. No arbitrary URI or SQL.

Ordinary command: `contentBatch`. [Token scope definitions](token-permissions.md#contentbatch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("contentBatch", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "contentBatch"}))`. Lua: set `request.type = "contentBatch"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `operations` | Yes | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 32} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "operations": {
      "minItems": 1,
      "maxItems": 32,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "resource": {
            "description": "Resource from nativeDataStatus.resources.",
            "type": "string",
            "maxLength": 64,
            "enum": [
              "rawContacts",
              "contactData",
              "calendarEvents",
              "calendarReminders"
            ]
          },
          "values": {
            "description": "Allowlisted provider columns and primitive values. Unspecified columns remain unchanged.",
            "type": "object"
          },
          "id": {
            "maximum": 2147483647,
            "type": "integer",
            "minimum": 1
          },
          "backReferences": {
            "description": "Batch-only foreign-key column to earlier create-operation index, within the same provider.",
            "type": "object"
          },
          "operation": {
            "description": "create, update or delete. Updates and deletes require one positive row id.",
            "type": "string",
            "maxLength": 16,
            "enum": [
              "create",
              "update",
              "delete"
            ]
          }
        },
        "required": [
          "resource",
          "operation"
        ]
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "operations"
  ]
}
```

## dikciz_content_query

Read one bounded page from an allowlisted Android provider. Filter values use bound arguments. Query is literal substring search. Follow hasMore using offset plus returned item count.

Ordinary command: `contentQuery`. [Token scope definitions](token-permissions.md#contentquery). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("contentQuery", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "contentQuery"}))`. Lua: set `request.type = "contentQuery"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `columns` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 32} |
| `filter` | No | `object` | `Not declared` | Exact equality filters on allowlisted columns. Null matches SQL NULL. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `query` | No | `string` | `Not declared` | Literal substring matched against the resource search columns. {"maxLength": 256} |
| `resource` | Yes | `string` | `Not declared` | Resource from nativeDataStatus.resources. {"enum": ["contacts", "phones", "emails", "rawContacts", "contactData", "calendars", "calendarEvents", "calendarInstances", "calendarReminders", "sms", "callLog", "images", "audio", "videos"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "filter": {
      "description": "Exact equality filters on allowlisted columns. Null matches SQL NULL.",
      "type": "object"
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "resource": {
      "description": "Resource from nativeDataStatus.resources.",
      "type": "string",
      "maxLength": 64,
      "enum": [
        "contacts",
        "phones",
        "emails",
        "rawContacts",
        "contactData",
        "calendars",
        "calendarEvents",
        "calendarInstances",
        "calendarReminders",
        "sms",
        "callLog",
        "images",
        "audio",
        "videos"
      ]
    },
    "columns": {
      "minItems": 1,
      "maxItems": 32,
      "type": "array",
      "items": {
        "description": "Allowlisted column.",
        "type": "string",
        "maxLength": 64
      }
    },
    "query": {
      "description": "Literal substring matched against the resource search columns.",
      "type": "string",
      "maxLength": 256
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "resource"
  ]
}
```

## dikciz_content_write

Create, update or delete a single Android provider row. Native data status lists writable resources and columns. SMS history stays read-only. Android permissions and provider rules apply.

Ordinary command: `contentWrite`. [Token scope definitions](token-permissions.md#contentwrite). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("contentWrite", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "contentWrite"}))`. Lua: set `request.type = "contentWrite"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 2147483647} |
| `operation` | Yes | `string` | `Not declared` | create, update or delete. Updates and deletes require one positive row id. {"enum": ["create", "update", "delete"], "maxLength": 16} |
| `resource` | Yes | `string` | `Not declared` | Resource from nativeDataStatus.resources. {"enum": ["rawContacts", "contactData", "calendarEvents", "calendarReminders"], "maxLength": 64} |
| `values` | No | `object` | `Not declared` | Allowlisted provider columns and primitive values. Unspecified columns remain unchanged. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "resource": {
      "description": "Resource from nativeDataStatus.resources.",
      "type": "string",
      "maxLength": 64,
      "enum": [
        "rawContacts",
        "contactData",
        "calendarEvents",
        "calendarReminders"
      ]
    },
    "values": {
      "description": "Allowlisted provider columns and primitive values. Unspecified columns remain unchanged.",
      "type": "object"
    },
    "id": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 1
    },
    "operation": {
      "description": "create, update or delete. Updates and deletes require one positive row id.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "create",
        "update",
        "delete"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "resource",
    "operation"
  ]
}
```

## dikciz_context_mode_activate

Manually activate a context mode (modeId) or deactivate the active mode (omit modeId or null), restoring the pre-mode profile, theme and mode-set DND (chained switches preserve the original pre-mode composition). Manual activation and manual deactivation both hold for overrideMinutes (default 240, 0 to 1440) against trigger evaluation, so a still-matching trigger cannot immediately reactivate a hand-deactivated mode. dryRun returns the plan, writes nothing and works in safe mode. Optional expectedConfigRevision CAS. The DND portion applies only for the owner, explicit command.dndSet, a pinned owner gesture or the system trigger evaluator, and only when the mode is pinned and notification-policy access is granted; other callers (including launcher.edit.v5 and visual rules) apply profile/theme/dock/quiet and report dnd_not_authorized. Emits contextModeChanged. Blocked in safe mode unless dryRun. Needs explicit command.contextModeActivate or launcher.edit.v5.

Ordinary command: `contextModeActivate`. [Token scope definitions](token-permissions.md#contextmodeactivate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("contextModeActivate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "contextModeActivate"}))`. Lua: set `request.type = "contextModeActivate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `dryRun` | No | `boolean` | `Not declared` | Preview only: return plan, write nothing. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `modeId` | No | `string` | `Not declared` | Mode id to activate; omit or null to deactivate. {"maxLength": 80} |
| `overrideMinutes` | No | `integer` | `Not declared` | Manual override hold, 0 to 1440 minutes. Defaults to 240. {"minimum": 0, "maximum": 1440} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dryRun": {
      "description": "Preview only: return plan, write nothing.",
      "type": "boolean"
    },
    "modeId": {
      "description": "Mode id to activate; omit or null to deactivate.",
      "type": "string",
      "maxLength": 80
    },
    "overrideMinutes": {
      "description": "Manual override hold, 0 to 1440 minutes. Defaults to 240.",
      "maximum": 1440,
      "type": "integer",
      "minimum": 0
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_context_modes_get

Read context modes: id, title, enabled, priority, profile/theme/dock/cardsQuiet/dndFilter/gesture composition, triggers (timeWindow, batteryBelow/Above, charging, wifiConnected, wifiSsid, locationRadius), cooldown/dwell, active mode and activation reason, trigger availability (location and SSID triggers are unavailable in the hardened build: no location permission declared), and whether each mode DND portion is pinned. Bundle holders see trigger kinds only; SSID/location values need owner or explicit command.contextModesGet. Needs explicit command.contextModesGet, launcher.read.v4 or launcher.edit.v5.

Ordinary command: `contextModesGet`. [Token scope definitions](token-permissions.md#contextmodesget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("contextModesGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "contextModesGet"}))`. Lua: set `request.type = "contextModesGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_context_modes_update

Validated partial update: patch {upsert?[{id,title,enabled,priority,profileId?,themeId?,dockMode?,dockCount?,cardsQuiet?,dndFilter?,gestureMappings?,triggers,cooldownMinutes?,dwellMinutes?}], delete?[modeId]}. Deleting the active mode is rejected; deactivate first. Upserting the active mode reapplies its composition in the same revision (removals revert profile/theme/DND); disabling the active mode deactivates it with manual-override protection. DND pinning needs the owner or explicit command.dndSet: an edit.v5 save updates composition but never pins (result dndPinning:not_authorized), and a mode edited directly in the config file loses its DND pin until re-saved with DND authority (profile/dock/quiet still apply, DND reports dnd_not_pinned). Deleting a mode revokes its pins. Introducing a toggleDnd gesture override additionally needs DND authority. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.contextModesUpdate or launcher.edit.v5.

Ordinary command: `contextModesUpdate`. [Token scope definitions](token-permissions.md#contextmodesupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("contextModesUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "contextModesUpdate"}))`. Lua: set `request.type = "contextModesUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `patch` | Yes | `object` | `Not declared` | Patch object: upsert array and/or delete array of mode ids. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "description": "Patch object: upsert array and/or delete array of mode ids.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_control_ports_get

Read configured control listener ports, listen address, keepalive and record validity. Non-sensitive: launcher.read.v5. Never returns a file path. Works in safe mode.

Ordinary command: `controlPortsGet`. [Token scope definitions](token-permissions.md#controlportsget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("controlPortsGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "controlPortsGet"}))`. Lua: set `request.type = "controlPortsGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_control_ports_set

Set control listener ports (1024..65535, distinct). Sensitive and owner-only. There is deliberately no listen-address field: the address is phone-only and is preserved, as is keepalive. Listeners restart and existing connections close; reconnect on the new ports.

Ordinary command: `controlPortsSet`. [Token scope definitions](token-permissions.md#controlportsset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("controlPortsSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "controlPortsSet"}))`. Lua: set `request.type = "controlPortsSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `mcpPort` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 1024, "maximum": 65535} |
| `websocketPort` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 1024, "maximum": 65535} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mcpPort": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 1024
    },
    "websocketPort": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 1024
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "websocketPort",
    "mcpPort"
  ]
}
```

## dikciz_control_status

Read the complete local command contract, limits, transports, and safe-mode state.

Ordinary command: `controlStatus`. [Token scope definitions](token-permissions.md#controlstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("controlStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "controlStatus"}))`. Lua: set `request.type = "controlStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_crash_logs

List crash logs, or read one by name (crash-<epochMillis>-<pid>.log) with head-kept redacted text. No path argument is accepted. diagnostics.read.

Ordinary command: `crashLogs`. [Token scope definitions](token-permissions.md#crashlogs). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("crashLogs", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "crashLogs"}))`. Lua: set `request.type = "crashLogs"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `maxBytes` | No | `integer` | `32768` | See the complete schema below. {"minimum": 4096, "maximum": 65536} |
| `name` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "name": {
      "type": "string",
      "maxLength": 64
    },
    "maxBytes": {
      "default": 32768,
      "maximum": 65536,
      "type": "integer",
      "minimum": 4096
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_custom_app_alert

Show/close a reusable dimmed urgent countdown modal with a notification fallback and cancel button. show needs episodeId, durationMilliseconds, title, detail, cancelLabel, cancelEvent. Optional announcement/finalAnnouncement are spoken via offline TTS, {seconds} is substituted. Cancellation dispatches cancelEvent to this app. Requires enabled notifications and high-priority alert channel. The response reports requested presentation; inspect customAppRead.alert for observed state. Android protected screens may hide overlays.

Ordinary command: `customAppAlert`. [Token scope definitions](token-permissions.md#customappalert). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppAlert", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppAlert"}))`. Lua: set `request.type = "customAppAlert"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["show", "close"], "maxLength": 96} |
| `announcement` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 2000} |
| `appId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64, "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}"} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cancelEvent` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 96, "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}"} |
| `cancelLabel` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `detail` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 2000} |
| `durationMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1000, "maximum": 3600000} |
| `episodeId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 120} |
| `finalAnnouncement` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 2000} |
| `title` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 120} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "finalAnnouncement": {
      "type": "string",
      "maxLength": 2000
    },
    "durationMilliseconds": {
      "maximum": 3600000,
      "type": "integer",
      "minimum": 1000
    },
    "cancelLabel": {
      "type": "string",
      "maxLength": 80
    },
    "cancelEvent": {
      "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}",
      "type": "string",
      "maxLength": 96
    },
    "appId": {
      "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
      "type": "string",
      "maxLength": 64
    },
    "action": {
      "type": "string",
      "maxLength": 96,
      "enum": [
        "show",
        "close"
      ]
    },
    "detail": {
      "type": "string",
      "maxLength": 2000
    },
    "episodeId": {
      "type": "string",
      "maxLength": 120
    },
    "title": {
      "type": "string",
      "maxLength": 120
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "announcement": {
      "type": "string",
      "maxLength": 2000
    }
  },
  "required": [
    "appId",
    "action"
  ]
}
```

## dikciz_custom_app_control

open starts an app and opens its UI; enable starts it without permission approval; disable stops it and cancels timers and alerts; remove requires confirm=true and deletes only this app's directory; export writes a bounded .dikciz-app.zip; import requires path and confirm=true and installs a new enabled app. Apps inherit Frecency Android access. Export excludes state and runtime files. To copy an app, install its source with a different manifest.id for an independent instance.

Ordinary command: `customAppControl`. [Token scope definitions](token-permissions.md#customappcontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppControl"}))`. Lua: set `request.type = "customAppControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["open", "enable", "disable", "remove", "export", "import"], "maxLength": 96} |
| `appId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64, "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}"} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirm` | No | `boolean` | `Not declared` | See the complete schema below. |
| `path` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 4096} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "type": "boolean"
    },
    "path": {
      "type": "string",
      "maxLength": 4096
    },
    "appId": {
      "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
      "type": "string",
      "maxLength": 64
    },
    "action": {
      "type": "string",
      "maxLength": 96,
      "enum": [
        "open",
        "enable",
        "disable",
        "remove",
        "export",
        "import"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_custom_app_event

Synchronously invoke an enabled app's Lua/JS on_event/onEvent handler. event is a name, payload an object. Returns outcome/status/result and current state. A handler result.error with code/message becomes the canonical command error. Shared budgets apply. Calls serialize with timers and cancellation. interruptRunning=true blocks subsequent effects from an already running handler before this event acquires its execution lock. No automatic retry of effects.

Ordinary command: `customAppEvent`. [Token scope definitions](token-permissions.md#customappevent). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppEvent", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppEvent"}))`. Lua: set `request.type = "customAppEvent"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `appId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64, "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}"} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `event` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 96, "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}"} |
| `interruptRunning` | No | `boolean` | `Not declared` | Immediately refuse further mutating host calls from the running handler before queuing this event, for cancellation controls. |
| `payload` | No | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "payload": {
      "type": "object"
    },
    "appId": {
      "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
      "type": "string",
      "maxLength": 64
    },
    "event": {
      "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}",
      "type": "string",
      "maxLength": 96
    },
    "interruptRunning": {
      "description": "Immediately refuse further mutating host calls from the running handler before queuing this event, for cancellation controls.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "appId",
    "event"
  ]
}
```

## dikciz_custom_app_install

Install or replace a complete app bundle after confirm=true. Supply expectedRevision from customAppRead for edits, or an empty string for create only. manifest has version:1,id,title,description,language (lua/javascript), optional commands (legacy metadata), events (event names), optional locationMonitoring boolean. Sources use html/css/javascript/backgroundSource. New apps start enabled and inherit Frecency Android access. Replacing requires no pending timers or alert and preserves data and running/stopped state. All entrypoints share validation.

Ordinary command: `customAppInstall`. [Token scope definitions](token-permissions.md#customappinstall). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppInstall", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppInstall"}))`. Lua: set `request.type = "customAppInstall"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `backgroundSource` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 262144} |
| `confirm` | Yes | `boolean` | `Not declared` | See the complete schema below. |
| `css` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 262144} |
| `expectedRevision` | No | `string` | `Not declared` | Observed sourceRevision for replacement. Empty means create only. {"maxLength": 64, "pattern": "^(?:[0-9a-f]{64})?$"} |
| `html` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 262144} |
| `javascript` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 262144} |
| `manifest` | Yes | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "type": "boolean"
    },
    "backgroundSource": {
      "type": "string",
      "maxLength": 262144
    },
    "css": {
      "type": "string",
      "maxLength": 262144
    },
    "manifest": {
      "additionalProperties": false,
      "type": "object",
      "properties": {
        "locationMonitoring": {
          "type": "boolean"
        },
        "description": {
          "minLength": 1,
          "type": "string",
          "maxLength": 2000
        },
        "language": {
          "type": "string",
          "maxLength": 96,
          "enum": [
            "lua",
            "javascript"
          ]
        },
        "id": {
          "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
          "type": "string",
          "maxLength": 64
        },
        "locationWhileStreaming": {
          "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
          "description": "Gate native location subscriptions on this Boolean state key and an active background sensor stream owned by the app.",
          "type": "string",
          "maxLength": 64
        },
        "title": {
          "minLength": 1,
          "type": "string",
          "maxLength": 120
        },
        "version": {
          "maximum": 1,
          "type": "integer",
          "minimum": 1
        },
        "commands": {
          "maxItems": 128,
          "uniqueItems": true,
          "description": "Optional legacy metadata; apps inherit Frecency Android access without command restrictions.",
          "type": "array",
          "items": {
            "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}",
            "type": "string",
            "maxLength": 96
          }
        },
        "events": {
          "maxItems": 128,
          "uniqueItems": true,
          "type": "array",
          "items": {
            "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}",
            "type": "string",
            "maxLength": 96
          }
        },
        "eventSubscriptions": {
          "maxItems": 128,
          "description": "Canonical event subscription objects, as in HTML widget eventSubscriptions. Use event, minimumIntervalMilliseconds and event-specific sensorTypes/samplingPeriodMicroseconds/locationPrecision/alarmIntervalMilliseconds/healthRefreshIntervalMilliseconds/packageNames. See the event recipe.",
          "type": "array",
          "items": {
            "type": "object"
          }
        }
      },
      "required": [
        "version",
        "id",
        "title",
        "description",
        "language",
        "events"
      ]
    },
    "html": {
      "type": "string",
      "maxLength": 262144
    },
    "expectedRevision": {
      "pattern": "^(?:[0-9a-f]{64})?$",
      "description": "Observed sourceRevision for replacement. Empty means create only.",
      "type": "string",
      "maxLength": 64
    },
    "javascript": {
      "type": "string",
      "maxLength": 262144
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "manifest",
    "html",
    "confirm"
  ]
}
```

## dikciz_custom_app_read

Read one app manifest, full HTML/CSS/JS, optional Lua/JS background source, sourceRevision, state, run status and durable timers. Sources live under /sdcard/Dikciz/apps/<appId>. This read can contain private app data and requires an explicit operation grant for scoped remote clients.

Ordinary command: `customAppRead`. [Token scope definitions](token-permissions.md#customappread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppRead"}))`. Lua: set `request.type = "customAppRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `appId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64, "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}"} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "appId": {
      "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "appId"
  ]
}
```

## dikciz_custom_app_runtime

Read native clock/boot identity, Android access, notification/channel availability and app service state. Elapsed time is monotonic within boot. Does not grant access or start effects.

Ordinary command: `customAppRuntime`. [Token scope definitions](token-permissions.md#customappruntime). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppRuntime", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppRuntime"}))`. Lua: set `request.type = "customAppRuntime"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_custom_app_schedule

Schedule/cancel one durable app timer by timerId, or cancelAll. schedule needs delayMilliseconds (1000..604800000), event and optional payload. Same ID replaces only pending work; a unique generation identifies each delivery. Android can delay alarms. A claimed timer is never automatically replayed after a crash; interrupted/rebooted work needs review. Timer cancellation cannot recall submitted effects. Scheduling starts a visible service with Stop.

Ordinary command: `customAppSchedule`. [Token scope definitions](token-permissions.md#customappschedule). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppSchedule", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppSchedule"}))`. Lua: set `request.type = "customAppSchedule"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["schedule", "cancel", "cancelAll"], "maxLength": 96} |
| `appId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64, "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}"} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `delayMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1000, "maximum": 604800000} |
| `event` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 96, "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}"} |
| `payload` | No | `object` | `Not declared` | See the complete schema below. |
| `timerId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64, "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}"} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "payload": {
      "type": "object"
    },
    "appId": {
      "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
      "type": "string",
      "maxLength": 64
    },
    "action": {
      "type": "string",
      "maxLength": 96,
      "enum": [
        "schedule",
        "cancel",
        "cancelAll"
      ]
    },
    "delayMilliseconds": {
      "maximum": 604800000,
      "type": "integer",
      "minimum": 1000
    },
    "event": {
      "pattern": "[A-Za-z][A-Za-z0-9_.-]{0,95}",
      "type": "string",
      "maxLength": 96
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "timerId": {
      "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
      "type": "string",
      "maxLength": 64
    }
  },
  "required": [
    "appId",
    "action"
  ]
}
```

## dikciz_custom_app_state

Read or atomically replace app state.json. replace requires state. Backends and UI share this state. Script patchState actions merge keys. Use customAppRead for a read-only agent. App bindings default to their own appId and may explicitly address another app.

Ordinary command: `customAppState`. [Token scope definitions](token-permissions.md#customappstate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppState", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppState"}))`. Lua: set `request.type = "customAppState"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["read", "replace"], "maxLength": 96} |
| `appId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64, "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}"} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `state` | No | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "appId": {
      "pattern": "[A-Za-z][A-Za-z0-9_-]{0,63}",
      "type": "string",
      "maxLength": 64
    },
    "action": {
      "type": "string",
      "maxLength": 96,
      "enum": [
        "read",
        "replace"
      ]
    },
    "state": {
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "appId",
    "action"
  ]
}
```

## dikciz_custom_apps_list

List installed editable Frecency apps. Follow hasMore; disabled apps cannot execute background code. Apps are independent of Android APKs.

Ordinary command: `customAppsList`. [Token scope definitions](token-permissions.md#customappslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("customAppsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "customAppsList"}))`. Lua: set `request.type = "customAppsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_data_projection

Read one narrow data projection: agenda (calendar instances in the next hours, title/begin/end/allDay/location only), contacts (display name, starred, hasPhone only; never numbers or emails), frecency (ranked labels and components, hidden apps excluded, no counts or scores), notifications (the policy-filtered important projection, no action tokens), device (battery/charging/storage/network) or clock (time, timezone, next alarm). Agenda/contacts need the Android read permission plus phone enrolment and degrade to state=unavailable with a reason. Placed widgets need a per-widget consent for this exact kind and source; other actors need the explicit command.dataProjection.kind.<kind> grant. No bundle includes projections.

Ordinary command: `dataProjection`. [Token scope definitions](token-permissions.md#dataprojection). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("dataProjection", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "dataProjection"}))`. Lua: set `request.type = "dataProjection"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `hours` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 168} |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["agenda", "contacts", "frecency", "notifications", "device", "clock"], "maxLength": 64} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 50} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "hours": {
      "maximum": 168,
      "type": "integer",
      "minimum": 1
    },
    "kind": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "agenda",
        "contacts",
        "frecency",
        "notifications",
        "device",
        "clock"
      ]
    },
    "limit": {
      "maximum": 50,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "kind"
  ]
}
```

## dikciz_data_surface_get

Read data-surface state: per-domain content enrolments (calendar/contacts/sms/callLog/media, read and write, with Android permission declared/granted state), per-widget projection consents, file-index configuration and index summary, and sensor-trigger definitions. Owner-only and non-delegable: explicit command.dataSurfaceGet grants are inert. Works in safe mode.

Ordinary command: `dataSurfaceGet`. [Token scope definitions](token-permissions.md#datasurfaceget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("dataSurfaceGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "dataSurfaceGet"}))`. Lua: set `request.type = "dataSurfaceGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_data_surface_update

Update data-surface state. Owner-only. Enrolments, widget consents, file-index enablement/roots and reset are phone-only (owner UI) and refused for owner tokens; sensor-trigger definitions and file-index maximumFiles/extensions may be owner-token authored. patch fields: reset, enrolments[{domain,read,write}], widgetConsents[{widgetAddress,kind,enabled}] (the source hash is captured on the phone from the current widget, never supplied), fileIndex{enabled,roots,maximumFiles,extensions}, sensorTriggers[{id,kind,enabled,mode,enterThreshold,exitThreshold,minimumIntervalMilliseconds}] (full replacement list). Optional expectedRevision CAS from dataSurfaceGet. Disabling the file index destroys the stored index.

Ordinary command: `dataSurfaceUpdate`. [Token scope definitions](token-permissions.md#datasurfaceupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("dataSurfaceUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "dataSurfaceUpdate"}))`. Lua: set `request.type = "dataSurfaceUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `fieldClass` | No | `string` | `Not declared` | Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only. {"maxLength": 16} |
| `patch` | Yes | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "type": "object"
    },
    "expectedRevision": {
      "type": "string",
      "maxLength": 80
    },
    "fieldClass": {
      "description": "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only.",
      "type": "string",
      "maxLength": 16
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_device_connection_close

Close a retained device connection and release claimed hardware. Completed effects remain.

Ordinary command: `deviceConnectionClose`. [Token scope definitions](token-permissions.md#deviceconnectionclose). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("deviceConnectionClose", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "deviceConnectionClose"}))`. Lua: set `request.type = "deviceConnectionClose"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_device_connection_exchange

One serialized operation on a retained connection. RFCOMM writes optional dataBase64 and reads at most readBytes; a chunk is not a complete message. USB action control/bulk/interrupt uses the claimed interface. NFC action transceive/readNdef/writeNdef. GATT action discover/read/write/subscribe/unsubscribe/notifications, with exact service/characteristic UUIDs. Timeout closes the connection; accepted writes can be partial. All exchange actions are mutating for access control.

Ordinary command: `deviceConnectionExchange`. [Token scope definitions](token-permissions.md#deviceconnectionexchange). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("deviceConnectionExchange", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "deviceConnectionExchange"}))`. Lua: set `request.type = "deviceConnectionExchange"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["control", "bulk", "interrupt", "transceive", "readNdef", "writeNdef", "discover", "read", "write", "subscribe", "unsubscribe", "notifications"], "minLength": 1, "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `characteristicInstanceId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `characteristicUuid` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 40} |
| `cursor` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 9223372036854775807} |
| `dataBase64` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 0, "maxLength": 87384} |
| `endpointAddress` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |
| `index` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 65535} |
| `readBytes` | No | `integer` | `4096` | See the complete schema below. {"minimum": 0, "maximum": 65536} |
| `request` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `requestType` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `serviceInstanceId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `serviceUuid` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 40} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |
| `value` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 65535} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cursor": {
      "default": 0,
      "maximum": 9223372036854775807,
      "type": "integer",
      "minimum": 0
    },
    "request": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "requestType": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "index": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 0
    },
    "serviceInstanceId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "characteristicUuid": {
      "minLength": 1,
      "type": "string",
      "maxLength": 40
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "endpointAddress": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "dataBase64": {
      "minLength": 0,
      "type": "string",
      "maxLength": 87384
    },
    "action": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32,
      "enum": [
        "control",
        "bulk",
        "interrupt",
        "transceive",
        "readNdef",
        "writeNdef",
        "discover",
        "read",
        "write",
        "subscribe",
        "unsubscribe",
        "notifications"
      ]
    },
    "readBytes": {
      "default": 4096,
      "maximum": 65536,
      "type": "integer",
      "minimum": 0
    },
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "value": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 0
    },
    "characteristicInstanceId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "serviceUuid": {
      "minLength": 1,
      "type": "string",
      "maxLength": 40
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_device_connection_open

Open a retained rfcomm, gatt, usb or nfc connection for multiple commands. At most eight active; default lifetime five minutes, configurable up to one hour. Process death closes hardware. Bluetooth uses address and serviceUuid for rfcomm; USB requires deviceId and owner-granted access; NFC requires foreground and a presented tag. No payment interpretation or automatic retries.

Ordinary command: `deviceConnectionOpen`. [Token scope definitions](token-permissions.md#deviceconnectionopen). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("deviceConnectionOpen", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "deviceConnectionOpen"}))`. Lua: set `request.type = "deviceConnectionOpen"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `address` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `deviceId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `interfaceIndex` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["rfcomm", "gatt", "usb", "nfc"], "minLength": 1, "maxLength": 16} |
| `maximumDurationMilliseconds` | No | `integer` | `300000` | See the complete schema below. {"minimum": 1000, "maximum": 3600000} |
| `secure` | No | `boolean` | `Not declared` | See the complete schema below. |
| `serviceUuid` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 40} |
| `technology` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["IsoDep", "NfcA", "NfcB", "NfcF", "NfcV", "Ndef", "MifareClassic", "MifareUltralight"], "minLength": 1, "maxLength": 32} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "address": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32
    },
    "kind": {
      "minLength": 1,
      "type": "string",
      "maxLength": 16,
      "enum": [
        "rfcomm",
        "gatt",
        "usb",
        "nfc"
      ]
    },
    "maximumDurationMilliseconds": {
      "default": 300000,
      "maximum": 3600000,
      "type": "integer",
      "minimum": 1000
    },
    "interfaceIndex": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "technology": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32,
      "enum": [
        "IsoDep",
        "NfcA",
        "NfcB",
        "NfcF",
        "NfcV",
        "Ndef",
        "MifareClassic",
        "MifareUltralight"
      ]
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "secure": {
      "type": "boolean"
    },
    "deviceId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "serviceUuid": {
      "minLength": 1,
      "type": "string",
      "maxLength": 40
    }
  },
  "required": [
    "kind"
  ]
}
```

## dikciz_device_connection_read

Read connection lifecycle metadata without opening or transferring data.

Ordinary command: `deviceConnectionRead`. [Token scope definitions](token-permissions.md#deviceconnectionread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("deviceConnectionRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "deviceConnectionRead"}))`. Lua: set `request.type = "deviceConnectionRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_device_connections_list

Read a paginated list of retained connection metadata. Inactive entries expire after five minutes.

Ordinary command: `deviceConnectionsList`. [Token scope definitions](token-permissions.md#deviceconnectionslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("deviceConnectionsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "deviceConnectionsList"}))`. Lua: set `request.type = "deviceConnectionsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_device_info

Read the running package, version, process and launcher instance, plus Android device information.

Ordinary command: `deviceInfo`. [Token scope definitions](token-permissions.md#deviceinfo). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("deviceInfo", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "deviceInfo"}))`. Lua: set `request.type = "deviceInfo"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_device_state

Read screen, battery, charging, audio, network, RAM, storage, CPU samples and bounded sensor inventory. System CPU may be unavailable under Android restrictions; sensor inventory does not claim live readings.

Ordinary command: `deviceState`. [Token scope definitions](token-permissions.md#devicestate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("deviceState", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "deviceState"}))`. Lua: set `request.type = "deviceState"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_diagnostics

Read local control-plane diagnostics.

Ordinary command: `diagnostics`. [Token scope definitions](token-permissions.md#diagnostics). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("diagnostics", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "diagnostics"}))`. Lua: set `request.type = "diagnostics"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_diagnostics_bundle

One redacted diagnostics bundle (256 KiB hard cap): status, listener and tsnet projections, launcher log tail, newest crash log, script logs. Components the caller may not read are omitted explicitly, never silently included. Never contains the config document, tokens, screenshots, file contents, absolute paths or the tsnet auth URL. diagnostics.read; not safe-mode allowed.

Ordinary command: `diagnosticsBundle`. [Token scope definitions](token-permissions.md#diagnosticsbundle). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("diagnosticsBundle", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "diagnosticsBundle"}))`. Lua: set `request.type = "diagnosticsBundle"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `includeCrash` | No | `boolean` | `true` | See the complete schema below. |
| `includeLogs` | No | `boolean` | `true` | See the complete schema below. |
| `includeScriptLogs` | No | `boolean` | `true` | See the complete schema below. |
| `includeTsnetLogs` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "includeCrash": {
      "default": true,
      "type": "boolean"
    },
    "includeScriptLogs": {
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
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_display_screenshot

Capture the visible Android display, including other apps, through owner-enabled Accessibility on Android 11+. Secure windows and system rate limits still apply.

Ordinary command: `displayScreenshot`. [Token scope definitions](token-permissions.md#displayscreenshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("displayScreenshot", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "displayScreenshot"}))`. Lua: set `request.type = "displayScreenshot"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_dnd_get

Read the Do Not Disturb interruption filter (all, priority, none, alarms), whether notification-policy access is granted, whether DND can be set, and the Settings recovery action when access is ungranted. ACCESS_NOTIFICATION_POLICY is special access: owner-granted and revocable in Android Settings, default ungranted, and it grants no notification content access. Needs explicit command.dndGet or device.read.v2.

Ordinary command: `dndGet`. [Token scope definitions](token-permissions.md#dndget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("dndGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "dndGet"}))`. Lua: set `request.type = "dndGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_dnd_set

Set the Do Not Disturb interruption filter (all, priority, none, alarms). Requires owner-granted notification-policy access; without it the result is permission_required with the Settings recovery action and nothing changes. Outcomes: applied (verified by re-read), requested, permission_required, unavailable. Explicit command.dndSet grant only; no bundle includes it. Blocked in safe mode.

Ordinary command: `dndSet`. [Token scope definitions](token-permissions.md#dndset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("dndSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "dndSet"}))`. Lua: set `request.type = "dndSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `filter` | Yes | `string` | `Not declared` | Interruption filter: all, priority, none or alarms. {"maxLength": 32} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "filter": {
      "description": "Interruption filter: all, priority, none or alarms.",
      "type": "string",
      "maxLength": 32
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "filter"
  ]
}
```

## dikciz_document_scan

Create cleaned JPEG pages and an image PDF from 1..20 accessible images. Optional normalized clockwise corners correct perspective; absent corners retain the full image. This does not claim automatic edge detection or a searchable PDF text layer. Use imageRecognize on the returned pages for OCR. Output is saved in app capture storage; no image upload.

Ordinary command: `documentScan`. [Token scope definitions](token-permissions.md#documentscan). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("documentScan", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "documentScan"}))`. Lua: set `request.type = "documentScan"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `grayscale` | No | `boolean` | `true` | See the complete schema below. |
| `maxDimension` | No | `integer` | `2048` | See the complete schema below. {"minimum": 320, "maximum": 4096} |
| `pages` | Yes | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 20} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "pages": {
      "minItems": 1,
      "maxItems": 20,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "path": {
            "minLength": 1,
            "type": "string",
            "maxLength": 4096
          },
          "corners": {
            "minItems": 4,
            "maxItems": 4,
            "type": "array",
            "items": {
              "additionalProperties": false,
              "type": "object",
              "properties": {
                "x": {
                  "maximum": 1,
                  "type": "number",
                  "minimum": 0
                },
                "y": {
                  "maximum": 1,
                  "type": "number",
                  "minimum": 0
                }
              },
              "required": [
                "x",
                "y"
              ]
            }
          }
        },
        "required": [
          "path"
        ]
      }
    },
    "maxDimension": {
      "default": 2048,
      "maximum": 4096,
      "type": "integer",
      "minimum": 320
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "grayscale": {
      "default": true,
      "type": "boolean"
    }
  },
  "required": [
    "pages"
  ]
}
```

## dikciz_event_consumer_ack

Persist your actor-namespaced named consumer cursor after successful handling. Cursor must not move backwards or beyond the last dispatched event. Does not run actions. Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.

Ordinary command: `eventConsumerAck`. [Token scope definitions](token-permissions.md#eventconsumerack). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("eventConsumerAck", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "eventConsumerAck"}))`. Lua: set `request.type = "eventConsumerAck"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cursor` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 9007199254740991} |
| `name` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cursor": {
      "maximum": 9007199254740991,
      "type": "integer",
      "minimum": 0
    },
    "name": {
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "name",
    "cursor"
  ]
}
```

## dikciz_event_consumer_forget

Delete one of your actor-namespaced consumers' acknowledgements. A subsequent read starts at zero and may report an expired history gap. Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.

Ordinary command: `eventConsumerForget`. [Token scope definitions](token-permissions.md#eventconsumerforget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("eventConsumerForget", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "eventConsumerForget"}))`. Lua: set `request.type = "eventConsumerForget"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `name` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "name": {
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "name"
  ]
}
```

## dikciz_event_consumer_read

Read durable events after a named consumer's last acknowledged cursor. Reading never acknowledges. Consumers are actor-namespaced for every non-owner. Feed types are filtered by grant epoch: legacy events.read/explicit/commandAudit holders never receive T2 change-feed types, events.read.v2/commandChangeFeed alone sees only journal-always metadata, both epochs see the full journal. Inspect historyGap before continuing.

Ordinary command: `eventConsumerRead`. [Token scope definitions](token-permissions.md#eventconsumerread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("eventConsumerRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "eventConsumerRead"}))`. Lua: set `request.type = "eventConsumerRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `eventTypes` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 32} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `name` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `waitMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 30000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "waitMilliseconds": {
      "maximum": 30000,
      "type": "integer",
      "minimum": 0
    },
    "name": {
      "type": "string",
      "maxLength": 80
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "eventTypes": {
      "minItems": 1,
      "maxItems": 32,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 128
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "name"
  ]
}
```

## dikciz_event_consumers_list

List your actor-namespaced durable named event consumer cursors (owner sees all). Requires the matching explicit operation grant, events.read.v2, or a script journal bucket for scoped clients.

Ordinary command: `eventConsumersList`. [Token scope definitions](token-permissions.md#eventconsumerslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("eventConsumersList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "eventConsumersList"}))`. Lua: set `request.type = "eventConsumersList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_event_journal_configure

Adjust durable replay count, byte and age limits. Defaults are 2048 events, 8 MiB and 60 minutes. Lower limits immediately evict old history; limits persist across process death. Does not change native sensor/location subscriptions.

Ordinary command: `eventJournalConfigure`. [Token scope definitions](token-permissions.md#eventjournalconfigure). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("eventJournalConfigure", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "eventJournalConfigure"}))`. Lua: set `request.type = "eventJournalConfigure"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `bufferBytes` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 65536, "maximum": 33554432} |
| `maximumEvents` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 16384} |
| `retentionMinutes` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 1440} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "maximumEvents": {
      "maximum": 16384,
      "type": "integer",
      "minimum": 1
    },
    "bufferBytes": {
      "maximum": 33554432,
      "type": "integer",
      "minimum": 65536
    },
    "retentionMinutes": {
      "maximum": 1440,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_event_journal_read

Replay actual automation events after cursor in the required journalId epoch, filtered by grant epoch (legacy holders never receive T2 change-feed types; change-feed-only holders see journal-always metadata only). Optional exact eventTypes filters, bounded long polling and pagination work across every ordinary binding. Known content fields and location coordinates are stripped recursively before journaling. Inspect historyGap/lostEvents and per-event omitted markers. Current Android source access is rechecked before returning retained payloads.

Ordinary command: `eventJournalRead`. [Token scope definitions](token-permissions.md#eventjournalread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("eventJournalRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "eventJournalRead"}))`. Lua: set `request.type = "eventJournalRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cursor` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 9007199254740991} |
| `eventTypes` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 32} |
| `journalId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `waitMilliseconds` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 30000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cursor": {
      "default": 0,
      "maximum": 9007199254740991,
      "type": "integer",
      "minimum": 0
    },
    "waitMilliseconds": {
      "default": 0,
      "maximum": 30000,
      "type": "integer",
      "minimum": 0
    },
    "journalId": {
      "type": "string",
      "maxLength": 36
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "eventTypes": {
      "minItems": 1,
      "maxItems": 32,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 128
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "journalId"
  ]
}
```

## dikciz_event_journal_status

Read durable automation-event replay epoch, cursors, retention and memory limits. Reading does not activate native subscriptions.

Ordinary command: `eventJournalStatus`. [Token scope definitions](token-permissions.md#eventjournalstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("eventJournalStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "eventJournalStatus"}))`. Lua: set `request.type = "eventJournalStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_file_index_rebuild

Rebuild the metadata-only file index from the enrolled roots: bounded walk (maximumFiles, depth 12, visited and time caps, truncation reported), symlinks never followed, hidden entries skipped, the Frecency config tree and protected private roots pruned on canonical paths. Explicit command.fileIndexRebuild grant only; no bundle includes rebuild. Search the result with dikciz_search_query collection=files (files.read.v2).

Ordinary command: `fileIndexRebuild`. [Token scope definitions](token-permissions.md#fileindexrebuild). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("fileIndexRebuild", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "fileIndexRebuild"}))`. Lua: set `request.type = "fileIndexRebuild"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_file_index_status

Read file-index status: enabled, enrolled roots with per-root state/counts, indexed entry count, build time, staleness and truncation. Metadata only; the index never stores file contents. Needs files.read.v2 or the explicit command.fileIndexStatus grant. Works in safe mode.

Ordinary command: `fileIndexStatus`. [Token scope definitions](token-permissions.md#fileindexstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("fileIndexStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "fileIndexStatus"}))`. Lua: set `request.type = "fileIndexStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_file_list

List one directory page in filesystem enumeration order. Follow hasMore with offset plus the returned item count; directory changes can alter enumeration order.

Ordinary command: `fileList`. [Token scope definitions](token-permissions.md#filelist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("fileList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "fileList"}))`. Lua: set `request.type = "fileList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `limit` | No | `integer` | `Not declared` | Maximum directory entries (1 to 500) or file bytes (1 to 262144). |
| `offset` | No | `integer` | `Not declared` | Nonnegative byte offset, or directory entry offset. Defaults to zero. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    },
    "offset": {
      "description": "Nonnegative byte offset, or directory entry offset. Defaults to zero.",
      "type": "integer"
    },
    "limit": {
      "description": "Maximum directory entries (1 to 500) or file bytes (1 to 262144).",
      "type": "integer"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "path"
  ]
}
```

## dikciz_file_manage

Stat, copy one regular file, move without overwrite, explicitly delete, or search accessible files by literal name substring. Recursive deletion is preflighted, bounded and refuses symlinks and credential ancestors. Search does not follow symlinks. Android filesystem access applies.

Ordinary command: `fileManage`. [Token scope definitions](token-permissions.md#filemanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("fileManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "fileManage"}))`. Lua: set `request.type = "fileManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | stat, copy, move, delete or search. {"enum": ["stat", "copy", "move", "delete", "search"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `destination` | No | `string` | `Not declared` | New absolute path, copy/move only. Existing destinations are never overwritten. {"maxLength": 4096} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `maximumEntries` | No | `integer` | `10000` | See the complete schema below. {"minimum": 1, "maximum": 100000} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `path` | Yes | `string` | `Not declared` | Absolute source file or directory path. {"maxLength": 4096} |
| `query` | No | `string` | `Not declared` | Literal case-insensitive name substring, search only. {"maxLength": 256} |
| `recursive` | No | `boolean` | `false` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "description": "Absolute source file or directory path.",
      "type": "string",
      "maxLength": 4096
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "query": {
      "description": "Literal case-insensitive name substring, search only.",
      "type": "string",
      "maxLength": 256
    },
    "destination": {
      "description": "New absolute path, copy/move only. Existing destinations are never overwritten.",
      "type": "string",
      "maxLength": 4096
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "action": {
      "description": "stat, copy, move, delete or search.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "stat",
        "copy",
        "move",
        "delete",
        "search"
      ]
    },
    "recursive": {
      "default": false,
      "type": "boolean"
    },
    "maximumEntries": {
      "default": 10000,
      "maximum": 100000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "path"
  ]
}
```

## dikciz_file_mkdir

Create a directory wherever Frecency can write. Optionally create missing parents.

Ordinary command: `fileMkdir`. [Token scope definitions](token-permissions.md#filemkdir). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("fileMkdir", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "fileMkdir"}))`. Lua: set `request.type = "fileMkdir"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `parents` | No | `boolean` | `Not declared` | Create missing parent directories. Defaults to false. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "parents": {
      "description": "Create missing parent directories. Defaults to false.",
      "type": "boolean"
    }
  },
  "required": [
    "path"
  ]
}
```

## dikciz_file_read

Read a bounded binary file chunk as base64. Follow nextOffset until eof is true.

Ordinary command: `fileRead`. [Token scope definitions](token-permissions.md#fileread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("fileRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "fileRead"}))`. Lua: set `request.type = "fileRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `limit` | No | `integer` | `Not declared` | Maximum directory entries (1 to 500) or file bytes (1 to 262144). |
| `offset` | No | `integer` | `Not declared` | Nonnegative byte offset, or directory entry offset. Defaults to zero. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    },
    "offset": {
      "description": "Nonnegative byte offset, or directory entry offset. Defaults to zero.",
      "type": "integer"
    },
    "limit": {
      "description": "Maximum directory entries (1 to 500) or file bytes (1 to 262144).",
      "type": "integer"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "path"
  ]
}
```

## dikciz_file_write

Create or explicitly overwrite a file at offset zero, or append a chunk only when offset equals its current size. Writing bytes does not directly execute them; changing watched script, app or configuration files can trigger reload and effects.

Ordinary command: `fileWrite`. [Token scope definitions](token-permissions.md#filewrite). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("fileWrite", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "fileWrite"}))`. Lua: set `request.type = "fileWrite"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `dataBase64` | Yes | `string` | `Not declared` | Strict base64 file bytes, at most 262144 decoded bytes per chunk. |
| `offset` | No | `integer` | `Not declared` | Nonnegative byte offset, or directory entry offset. Defaults to zero. |
| `overwrite` | No | `boolean` | `Not declared` | Allow replacing an existing file at offset zero. Defaults to false. |
| `path` | Yes | `string` | `Not declared` | Absolute filesystem path, using Android permissions granted to Frecency. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "path": {
      "description": "Absolute filesystem path, using Android permissions granted to Frecency.",
      "type": "string"
    },
    "offset": {
      "description": "Nonnegative byte offset, or directory entry offset. Defaults to zero.",
      "type": "integer"
    },
    "dataBase64": {
      "description": "Strict base64 file bytes, at most 262144 decoded bytes per chunk.",
      "type": "string"
    },
    "overwrite": {
      "description": "Allow replacing an existing file at offset zero. Defaults to false.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "dataBase64",
    "path"
  ]
}
```

## dikciz_find

Find one node by its stable semantic ID.

Ordinary command: `find`. [Token scope definitions](token-permissions.md#find). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("find", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "find"}))`. Lua: set `request.type = "find"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from dikciz_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "semanticId": {
      "description": "Stable Frecency semantic ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "semanticId"
  ]
}
```

## dikciz_frecency_explain

Ranked launchable apps with the per-app score breakdown: score, rank, and components (launches, decayedLaunches, daysSinceLastUsed, foregroundMinutes, searchSelections, notifications, freqScore, recencyScore, fgScore, searchScore, notificationScore, boost, pinned, excluded, hidden). Launch counts derive from activity-resumed usage events over the configured window; without usage access scores fall back to pins/boosts/label with usageAvailable false. Eligible apps rank first (pins, then score); excluded apps follow, flagged. Optional query filters label/package. Non-owner daysSinceLastUsed/foregroundMinutes are whole units and scores are rounded to two decimals. Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.frecencyExplain or apps.read.v3.

Ordinary command: `frecencyExplain`. [Token scope definitions](token-permissions.md#frecencyexplain). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("frecencyExplain", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "frecencyExplain"}))`. Lua: set `request.type = "frecencyExplain"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `includeHidden` | No | `boolean` | `Not declared` | Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"minimum": 1, "maximum": 512} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"minimum": 0, "maximum": 100000} |
| `query` | No | `string` | `Not declared` | Case-insensitive filter matched against the app label and its package name. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "includeHidden": {
      "description": "Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied.",
      "type": "boolean"
    },
    "query": {
      "description": "Case-insensitive filter matched against the app label and its package name.",
      "type": "string",
      "maxLength": 256
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_frecency_get

Read the effective frecency configuration with defaults merged: weights (frequency, recency, foreground, search, notification), halfLifeDays, windowDays, pins (components, always first), boosts (package multipliers), exclusions (never on the frequent surface) and hidden (packages hidden from drawer, search, dock, group previews and catalogue), plus usageAvailable and signal availability. Pins/hidden are sensitive: needs explicit command.frecencyGet, launcher.read.v3 or launcher.edit.v4; launcher.read/v2 do not include it.

Ordinary command: `frecencyGet`. [Token scope definitions](token-permissions.md#frecencyget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("frecencyGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "frecencyGet"}))`. Lua: set `request.type = "frecencyGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_frecency_update

Validated partial update of the frecency configuration; patch fields replace, absent fields keep, weights merge per-key. Bounds: weights 0..10, halfLifeDays 0.25..90, windowDays 1..90, pins at most 64 components/packages, boosts at most 256 packages at 0..10, exclusions/hidden at most 512 packages. Unknown packages are allowed and flagged in unknownPackages (apps get installed later). Journaled for undo. Hide is presentation, not access control: hidden apps stay launchable by explicit component. Needs explicit command.frecencyUpdate or launcher.edit.v4. Blocked in safe mode.

Ordinary command: `frecencyUpdate`. [Token scope definitions](token-permissions.md#frecencyupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("frecencyUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "frecencyUpdate"}))`. Lua: set `request.type = "frecencyUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `patch` | Yes | `object` | `Not declared` | Patch object: {weights?{frequency,recency,foreground,search,notification}, halfLifeDays?, windowDays?, pins?, boosts?, exclusions?, hidden?}. At least one field. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "description": "Patch object: {weights?{frequency,recency,foreground,search,notification}, halfLifeDays?, windowDays?, pins?, boosts?, exclusions?, hidden?}. At least one field.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_geocode

Forward/reverse geocode through the installed Android provider with a bounded wait. The provider may send query/coordinates to its network service. Explicit failure when unavailable. Android 13+.

Ordinary command: `geocode`. [Token scope definitions](token-permissions.md#geocode). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("geocode", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "geocode"}))`. Lua: set `request.type = "geocode"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | forward or reverse. {"enum": ["forward", "reverse"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `language` | No | `string` | `Not declared` | Optional BCP-47 language. {"maxLength": 64} |
| `latitude` | No | `number` | `Not declared` | See the complete schema below. {"minimum": -90, "maximum": 90} |
| `limit` | No | `integer` | `5` | See the complete schema below. {"minimum": 1, "maximum": 10} |
| `longitude` | No | `number` | `Not declared` | See the complete schema below. {"minimum": -180, "maximum": 180} |
| `query` | No | `string` | `Not declared` | Place/address for forward lookup. {"maxLength": 1024} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "query": {
      "description": "Place/address for forward lookup.",
      "type": "string",
      "maxLength": 1024
    },
    "latitude": {
      "maximum": 90,
      "type": "number",
      "minimum": -90
    },
    "limit": {
      "default": 5,
      "maximum": 10,
      "type": "integer",
      "minimum": 1
    },
    "action": {
      "description": "forward or reverse.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "forward",
        "reverse"
      ]
    },
    "language": {
      "description": "Optional BCP-47 language.",
      "type": "string",
      "maxLength": 64
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "longitude": {
      "maximum": 180,
      "type": "number",
      "minimum": -180
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_geofence_delete

Remove one saved geofence and stop its future event delivery.

Ordinary command: `geofenceDelete`. [Token scope definitions](token-permissions.md#geofencedelete). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("geofenceDelete", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "geofenceDelete"}))`. Lua: set `request.type = "geofenceDelete"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_geofence_save

Create/update one real-location geofence. Disabled by default. Enabled monitoring uses a visible foreground service. Emits geofence.enter, geofence.exit and optional geofence.dwell custom events. Accuracy and hysteresis suppress uncertain crossings. Open Frecency to enable.

Ordinary command: `geofenceSave`. [Token scope definitions](token-permissions.md#geofencesave). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("geofenceSave", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "geofenceSave"}))`. Lua: set `request.type = "geofenceSave"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dwellMilliseconds` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 3600000} |
| `enabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `id` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |
| `latitude` | Yes | `number` | `Not declared` | See the complete schema below. {"minimum": -90, "maximum": 90} |
| `longitude` | Yes | `number` | `Not declared` | See the complete schema below. {"minimum": -180, "maximum": 180} |
| `radiusMeters` | Yes | `number` | `Not declared` | See the complete schema below. {"minimum": 100, "maximum": 1000000} |
| `title` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 120} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dwellMilliseconds": {
      "default": 0,
      "maximum": 3600000,
      "type": "integer",
      "minimum": 0
    },
    "latitude": {
      "maximum": 90,
      "type": "number",
      "minimum": -90
    },
    "radiusMeters": {
      "maximum": 1000000,
      "type": "number",
      "minimum": 100
    },
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "title": {
      "minLength": 1,
      "type": "string",
      "maxLength": 120
    },
    "enabled": {
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "longitude": {
      "maximum": 180,
      "type": "number",
      "minimum": -180
    }
  },
  "required": [
    "title",
    "latitude",
    "longitude",
    "radiusMeters"
  ]
}
```

## dikciz_geofences_list

Read saved geofence states and observed distances, with pagination.

Ordinary command: `geofencesList`. [Token scope definitions](token-permissions.md#geofenceslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("geofencesList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "geofencesList"}))`. Lua: set `request.type = "geofencesList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_gestures_get

Read effective home gesture mappings (base, active profile override, active context-mode override) for swipeUp, swipeDown, swipeLeft, swipeRight, doubleTapEmpty, longPressEmpty, twoFingerSwipeUp and twoFingerSwipeDown. Actions: none, openDrawer, openSearch, selectPage, switchProfile, launchApp, toggleDnd (fires only when the mapping was pinned by a DND-authorized save; config-file/backup mappings are inert), runScript (activation-pinned scripts only, revalidated at fire time), activateContextMode. Horizontal swipes yield to paging unless at the edge page or edgeOnly is false. Gestures never fire over the dock, agent cards, chrome, widgets (except legacy bottom-zone swipeUp), dialogs, the drawer, keyguard, editing or safe mode. Needs explicit command.gesturesGet, launcher.read.v4 or launcher.edit.v5.

Ordinary command: `gesturesGet`. [Token scope definitions](token-permissions.md#gesturesget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("gesturesGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "gesturesGet"}))`. Lua: set `request.type = "gesturesGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_gestures_update

Validated partial update: patch {mappings?{<gesture>:{kind,pageId?,profileId?,component?,scriptId?,modeId?,edgeOnly?} or null to clear}}. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.gesturesUpdate or launcher.edit.v5; introducing or changing a toggleDnd mapping additionally needs the owner or explicit command.dndSet (launcher.edit.v5 alone is denied).

Ordinary command: `gesturesUpdate`. [Token scope definitions](token-permissions.md#gesturesupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("gesturesUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "gesturesUpdate"}))`. Lua: set `request.type = "gesturesUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS; mismatch fails with config_revision_conflict. {"maxLength": 80} |
| `patch` | Yes | `object` | `Not declared` | Patch object with a mappings object keyed by gesture name. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "description": "Patch object with a mappings object keyed by gesture name.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS; mismatch fails with config_revision_conflict.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_gnss_status

Observe one GNSS satellite-status callback during a bounded window. Does not start GPS or invent a fix. Requires fine location; no status is explicit. Registrations are removed after the request.

Ordinary command: `gnssStatus`. [Token scope definitions](token-permissions.md#gnssstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("gnssStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "gnssStatus"}))`. Lua: set `request.type = "gnssStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `timeoutMilliseconds` | No | `integer` | `1000` | See the complete schema below. {"minimum": 1, "maximum": 5000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "timeoutMilliseconds": {
      "default": 1000,
      "maximum": 5000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_grid_set

Replace the page grid used by every page. Reflow widget rectangles to fit, relocate collisions and remove overflow items in saved order. Return the saved grid and evictedWidgets with pageId/id records. Evicting app shortcuts leaves their apps installed.

Ordinary command: `gridSet`. [Token scope definitions](token-permissions.md#gridset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("gridSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "gridSet"}))`. Lua: set `request.type = "gridSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `columns` | Yes | `integer` | `Not declared` | Grid columns for every page. {"minimum": 1, "maximum": 12} |
| `gapDp` | Yes | `integer` | `Not declared` | Gap between cells in density pixels. {"minimum": 0, "maximum": 64} |
| `outerPaddingDp` | Yes | `integer` | `Not declared` | Padding between the page edge and the grid in density pixels. {"minimum": 0, "maximum": 64} |
| `rows` | Yes | `integer` | `Not declared` | Grid rows for every page. {"minimum": 1, "maximum": 12} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "columns": {
      "description": "Grid columns for every page.",
      "maximum": 12,
      "type": "integer",
      "minimum": 1
    },
    "gapDp": {
      "description": "Gap between cells in density pixels.",
      "maximum": 64,
      "type": "integer",
      "minimum": 0
    },
    "rows": {
      "description": "Grid rows for every page.",
      "maximum": 12,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "outerPaddingDp": {
      "description": "Padding between the page edge and the grid in density pixels.",
      "maximum": 64,
      "type": "integer",
      "minimum": 0
    }
  },
  "required": [
    "columns",
    "rows",
    "gapDp",
    "outerPaddingDp"
  ]
}
```

## dikciz_health_permissions_request

Ask the owner to review exact Health Connect record permissions. access is read/write/readWrite. Optional history/background access is separate. No silent grants or automatic retry.

Ordinary command: `healthPermissionsRequest`. [Token scope definitions](token-permissions.md#healthpermissionsrequest). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("healthPermissionsRequest", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "healthPermissionsRequest"}))`. Lua: set `request.type = "healthPermissionsRequest"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `access` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["read", "write", "readWrite"], "minLength": 1, "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `includeBackground` | No | `boolean` | `Not declared` | See the complete schema below. |
| `includeHistory` | No | `boolean` | `Not declared` | See the complete schema below. |
| `kinds` | Yes | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 16} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "includeHistory": {
      "type": "boolean"
    },
    "access": {
      "minLength": 1,
      "type": "string",
      "maxLength": 16,
      "enum": [
        "read",
        "write",
        "readWrite"
      ]
    },
    "includeBackground": {
      "type": "boolean"
    },
    "kinds": {
      "minItems": 1,
      "maxItems": 16,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "minLength": 1,
        "type": "string",
        "maxLength": 32,
        "enum": [
          "steps",
          "distance",
          "activeCalories",
          "totalCalories",
          "heartRate",
          "sleep",
          "exercise",
          "weight",
          "height",
          "hydration",
          "bodyFat",
          "bodyTemperature",
          "bloodPressure",
          "bloodGlucose",
          "oxygenSaturation",
          "floors"
        ]
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "kinds",
    "access"
  ]
}
```

## dikciz_health_records_aggregate

Read the provider's supported aggregate metrics, avoiding duplicate cumulative raw-source counting. Units match the catalogue. Null means no contributing records.

Ordinary command: `healthRecordsAggregate`. [Token scope definitions](token-permissions.md#healthrecordsaggregate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("healthRecordsAggregate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "healthRecordsAggregate"}))`. Lua: set `request.type = "healthRecordsAggregate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `endTimeMilliseconds` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 9223372036854775807} |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["steps", "distance", "activeCalories", "totalCalories", "heartRate", "sleep", "exercise", "weight", "height", "hydration", "bodyFat", "bodyTemperature", "bloodPressure", "bloodGlucose", "oxygenSaturation", "floors"], "minLength": 1, "maxLength": 32} |
| `startTimeMilliseconds` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 9223372036854775807} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "startTimeMilliseconds": {
      "maximum": 9223372036854775807,
      "type": "integer",
      "minimum": 0
    },
    "kind": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32,
      "enum": [
        "steps",
        "distance",
        "activeCalories",
        "totalCalories",
        "heartRate",
        "sleep",
        "exercise",
        "weight",
        "height",
        "hydration",
        "bodyFat",
        "bodyTemperature",
        "bloodPressure",
        "bloodGlucose",
        "oxygenSaturation",
        "floors"
      ]
    },
    "endTimeMilliseconds": {
      "maximum": 9223372036854775807,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "kind",
    "startTimeMilliseconds",
    "endTimeMilliseconds"
  ]
}
```

## dikciz_health_records_catalogue

Discover 16 supported Health Connect record kinds, canonical value units, aggregate metric names, provider availability and exact read/write grants.

Ordinary command: `healthRecordsCatalogue`. [Token scope definitions](token-permissions.md#healthrecordscatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("healthRecordsCatalogue", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "healthRecordsCatalogue"}))`. Lua: set `request.type = "healthRecordsCatalogue"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_health_records_delete

Delete only the exact selected record IDs that Health Connect allows this app to delete. Never deletes all history. Requires confirm=true.

Ordinary command: `healthRecordsDelete`. [Token scope definitions](token-permissions.md#healthrecordsdelete). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("healthRecordsDelete", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "healthRecordsDelete"}))`. Lua: set `request.type = "healthRecordsDelete"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirm` | Yes | `boolean` | `Not declared` | See the complete schema below. |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["steps", "distance", "activeCalories", "totalCalories", "heartRate", "sleep", "exercise", "weight", "height", "hydration", "bodyFat", "bodyTemperature", "bloodPressure", "bloodGlucose", "oxygenSaturation", "floors"], "minLength": 1, "maxLength": 32} |
| `recordIds` | Yes | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 50} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "type": "boolean"
    },
    "kind": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32,
      "enum": [
        "steps",
        "distance",
        "activeCalories",
        "totalCalories",
        "heartRate",
        "sleep",
        "exercise",
        "weight",
        "height",
        "hydration",
        "bodyFat",
        "bodyTemperature",
        "bloodPressure",
        "bloodGlucose",
        "oxygenSaturation",
        "floors"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "recordIds": {
      "minItems": 1,
      "maxItems": 50,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "minLength": 1,
        "type": "string",
        "maxLength": 256
      }
    }
  },
  "required": [
    "kind",
    "recordIds",
    "confirm"
  ]
}
```

## dikciz_health_records_read

Read one bounded page of a Health Connect kind in an epoch-millisecond range of at most 366 days. Follow nextPageToken. Android history/background access restrictions apply. Missing grants return a targeted healthPermissionsRequest recovery.

Ordinary command: `healthRecordsRead`. [Token scope definitions](token-permissions.md#healthrecordsread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("healthRecordsRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "healthRecordsRead"}))`. Lua: set `request.type = "healthRecordsRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `endTimeMilliseconds` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 9223372036854775807} |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["steps", "distance", "activeCalories", "totalCalories", "heartRate", "sleep", "exercise", "weight", "height", "hydration", "bodyFat", "bodyTemperature", "bloodPressure", "bloodGlucose", "oxygenSaturation", "floors"], "minLength": 1, "maxLength": 32} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `pageToken` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 4096} |
| `startTimeMilliseconds` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 9223372036854775807} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "startTimeMilliseconds": {
      "maximum": 9223372036854775807,
      "type": "integer",
      "minimum": 0
    },
    "kind": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32,
      "enum": [
        "steps",
        "distance",
        "activeCalories",
        "totalCalories",
        "heartRate",
        "sleep",
        "exercise",
        "weight",
        "height",
        "hydration",
        "bodyFat",
        "bodyTemperature",
        "bloodPressure",
        "bloodGlucose",
        "oxygenSaturation",
        "floors"
      ]
    },
    "endTimeMilliseconds": {
      "maximum": 9223372036854775807,
      "type": "integer",
      "minimum": 1
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "pageToken": {
      "minLength": 1,
      "type": "string",
      "maxLength": 4096
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "kind",
    "startTimeMilliseconds",
    "endTimeMilliseconds"
  ]
}
```

## dikciz_health_records_write

Insert/upsert 1..50 manually entered records of one kind. Every record requires stable clientRecordId, values, and either timeMilliseconds or start/endTimeMilliseconds according to the catalogue. Optional nonnegative clientRecordVersion controls replacement. UTC offsets are used. Only this app's origin is written. Heart-rate samples use timeMilliseconds/beatsPerMinute; sleep stages use start/endTimeMilliseconds/stage.

Ordinary command: `healthRecordsWrite`. [Token scope definitions](token-permissions.md#healthrecordswrite). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("healthRecordsWrite", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "healthRecordsWrite"}))`. Lua: set `request.type = "healthRecordsWrite"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["steps", "distance", "activeCalories", "totalCalories", "heartRate", "sleep", "exercise", "weight", "height", "hydration", "bodyFat", "bodyTemperature", "bloodPressure", "bloodGlucose", "oxygenSaturation", "floors"], "minLength": 1, "maxLength": 32} |
| `records` | Yes | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 50} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "records": {
      "minItems": 1,
      "maxItems": 50,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "startTimeMilliseconds": {
            "maximum": 9223372036854775807,
            "type": "integer",
            "minimum": 0
          },
          "endTimeMilliseconds": {
            "maximum": 9223372036854775807,
            "type": "integer",
            "minimum": 1
          },
          "values": {
            "type": "object"
          },
          "timeMilliseconds": {
            "maximum": 9223372036854775807,
            "type": "integer",
            "minimum": 0
          },
          "clientRecordId": {
            "minLength": 1,
            "type": "string",
            "maxLength": 80
          },
          "clientRecordVersion": {
            "maximum": 9223372036854775807,
            "type": "integer",
            "minimum": 0
          }
        },
        "required": [
          "clientRecordId",
          "values"
        ]
      }
    },
    "kind": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32,
      "enum": [
        "steps",
        "distance",
        "activeCalories",
        "totalCalories",
        "heartRate",
        "sleep",
        "exercise",
        "weight",
        "height",
        "hydration",
        "bodyFat",
        "bodyTemperature",
        "bloodPressure",
        "bloodGlucose",
        "oxygenSaturation",
        "floors"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "kind",
    "records"
  ]
}
```

## dikciz_home_get

Read pages keyed by home alias, stable page ID, and H/V address, with each page's widget map.

Ordinary command: `homeGet`. [Token scope definitions](token-permissions.md#homeget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("homeGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "homeGet"}))`. Lua: set `request.type = "homeGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_html_widget_renderer_crash

Crash one rendered HTML widget through Android's documented WebView test URL, then report the normal renderer-loss recovery through local logs.

Ordinary command: `htmlWidgetRendererCrash`. [Token scope definitions](token-permissions.md#htmlwidgetrenderercrash). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("htmlWidgetRendererCrash", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "htmlWidgetRendererCrash"}))`. Lua: set `request.type = "htmlWidgetRendererCrash"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "widgetAddress"
  ]
}
```

## dikciz_image_recognize

Read text, barcodes or both from an accessible image using bundled on-device models. Latin text recognition; barcode formats are reported as ML Kit constants. No image upload, link opening or instruction execution. Bounds refer to the processed rotated image. Unsupported/oversized inputs fail explicitly.

Ordinary command: `imageRecognize`. [Token scope definitions](token-permissions.md#imagerecognize). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("imageRecognize", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "imageRecognize"}))`. Lua: set `request.type = "imageRecognize"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `maxDimension` | No | `integer` | `2048` | See the complete schema below. {"minimum": 320, "maximum": 4096} |
| `maximumResults` | No | `integer` | `200` | See the complete schema below. {"minimum": 1, "maximum": 1000} |
| `maximumTextCharacters` | No | `integer` | `65536` | See the complete schema below. {"minimum": 1, "maximum": 262144} |
| `mode` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["text", "barcodes", "both"], "minLength": 1, "maxLength": 16} |
| `path` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 4096} |
| `rotationDegrees` | No | `integer` | `0` | See the complete schema below. {"enum": [0, 90, 180, 270], "minimum": 0, "maximum": 270} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mode": {
      "minLength": 1,
      "type": "string",
      "maxLength": 16,
      "enum": [
        "text",
        "barcodes",
        "both"
      ]
    },
    "maximumResults": {
      "default": 200,
      "maximum": 1000,
      "type": "integer",
      "minimum": 1
    },
    "path": {
      "minLength": 1,
      "type": "string",
      "maxLength": 4096
    },
    "rotationDegrees": {
      "default": 0,
      "maximum": 270,
      "type": "integer",
      "minimum": 0,
      "enum": [
        0,
        90,
        180,
        270
      ]
    },
    "maxDimension": {
      "default": 2048,
      "maximum": 4096,
      "type": "integer",
      "minimum": 320
    },
    "maximumTextCharacters": {
      "default": 65536,
      "maximum": 262144,
      "type": "integer",
      "minimum": 1
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "path"
  ]
}
```

## dikciz_image_stream_forget

Discard one finished visual stream and its retained images. Stop active capture first.

Ordinary command: `imageStreamForget`. [Token scope definitions](token-permissions.md#imagestreamforget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("imageStreamForget", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "imageStreamForget"}))`. Lua: set `request.type = "imageStreamForget"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_image_stream_read

Read complete bounded JPEG frames by exclusive cursor, with replay loss and actual terminal/hardware-cleanup state. No capture is started. Frames stay in process memory for five minutes after completion. Actor-bound (starter or owner only); retained display frames recheck the accessibility second gate. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `imageStreamRead`. [Token scope definitions](token-permissions.md#imagestreamread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("imageStreamRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "imageStreamRead"}))`. Lua: set `request.type = "imageStreamRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cursor` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 9007199254740991} |
| `limit` | No | `integer` | `1` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `waitMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 30000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cursor": {
      "maximum": 9007199254740991,
      "type": "integer",
      "minimum": 0
    },
    "waitMilliseconds": {
      "maximum": 30000,
      "type": "integer",
      "minimum": 0
    },
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "limit": {
      "default": 1,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_image_stream_start

Start bounded camera JPEG preview or Accessibility display frames with an owner Stop notification. Requires source camera/display and foreground startup. A persistent camera session is reused; display follows Android screenshot limits and secure-window restrictions, and needs the phone-only accessibility second gate. Streams are actor-bound: only the starter or owner may read/stop/forget them. Poll imageStreamRead for actual frames/errors. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `imageStreamStart`. [Token scope definitions](token-permissions.md#imagestreamstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("imageStreamStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "imageStreamStart"}))`. Lua: set `request.type = "imageStreamStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `bufferBytes` | No | `integer` | `1048576` | See the complete schema below. {"minimum": 262144, "maximum": 8388608} |
| `cameraId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `frameIntervalMilliseconds` | No | `integer` | `1000` | See the complete schema below. {"minimum": 500, "maximum": 10000} |
| `maxDimension` | No | `integer` | `640` | See the complete schema below. {"minimum": 320, "maximum": 1280} |
| `maximumDurationMilliseconds` | No | `integer` | `60000` | See the complete schema below. {"minimum": 1000, "maximum": 3600000} |
| `maximumEvents` | No | `integer` | `16` | See the complete schema below. {"minimum": 1, "maximum": 64} |
| `source` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["camera", "display"], "maxLength": 16} |
| `startupTimeoutMilliseconds` | No | `integer` | `10000` | See the complete schema below. {"minimum": 1000, "maximum": 30000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "frameIntervalMilliseconds": {
      "default": 1000,
      "maximum": 10000,
      "type": "integer",
      "minimum": 500
    },
    "maximumEvents": {
      "default": 16,
      "maximum": 64,
      "type": "integer",
      "minimum": 1
    },
    "cameraId": {
      "type": "string",
      "maxLength": 128
    },
    "maxDimension": {
      "default": 640,
      "maximum": 1280,
      "type": "integer",
      "minimum": 320
    },
    "maximumDurationMilliseconds": {
      "default": 60000,
      "maximum": 3600000,
      "type": "integer",
      "minimum": 1000
    },
    "bufferBytes": {
      "default": 1048576,
      "maximum": 8388608,
      "type": "integer",
      "minimum": 262144
    },
    "source": {
      "type": "string",
      "maxLength": 16,
      "enum": [
        "camera",
        "display"
      ]
    },
    "startupTimeoutMilliseconds": {
      "default": 10000,
      "maximum": 30000,
      "type": "integer",
      "minimum": 1000
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "source"
  ]
}
```

## dikciz_image_stream_stop

Stop one live visual stream, close its camera session and read hardwareReleaseConfirmed. Completed frames remain until forgotten or retention expiry.

Ordinary command: `imageStreamStop`. [Token scope definitions](token-permissions.md#imagestreamstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("imageStreamStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "imageStreamStop"}))`. Lua: set `request.type = "imageStreamStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_image_streams_list

List your retained visual stream metadata without frame payloads (owner sees all).

Ordinary command: `imageStreamsList`. [Token scope definitions](token-permissions.md#imagestreamslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("imageStreamsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "imageStreamsList"}))`. Lua: set `request.type = "imageStreamsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_intent

Dispatch an Android activity or broadcast intent using the launcher app's permissions.

Ordinary command: `intent`. [Token scope definitions](token-permissions.md#intent). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("intent", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "intent"}))`. Lua: set `request.type = "intent"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | Android intent action. {"maxLength": 2048} |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `data` | No | `string` | `Not declared` | Optional absolute Android intent data URI, such as an HTTPS browser destination. {"maxLength": 2048} |
| `intentType` | Yes | `string` | `Not declared` | Intent dispatch mode: activity or broadcast. {"maxLength": 32} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "intentType": {
      "description": "Intent dispatch mode: activity or broadcast.",
      "type": "string",
      "maxLength": 32
    },
    "data": {
      "description": "Optional absolute Android intent data URI, such as an HTTPS browser destination.",
      "type": "string",
      "maxLength": 2048
    },
    "action": {
      "description": "Android intent action.",
      "type": "string",
      "maxLength": 2048
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "intentType",
    "action"
  ]
}
```

## dikciz_intent_catalogue

Read-only intent catalogue as data: exported activities, deep-link intent filters (bounded resolution probes) or launcher shortcuts, optionally for one packageName, with query filter and paging. Discovery only; launching arbitrary exported activities is not granted by this tool. Package visibility is PackageManager-filtered (no QUERY_ALL_PACKAGES). Explicit command.intentCatalogue grant or apps.read.v2 only; apps.read is unchanged.

Ordinary command: `intentCatalogue`. [Token scope definitions](token-permissions.md#intentcatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("intentCatalogue", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "intentCatalogue"}))`. Lua: set `request.type = "intentCatalogue"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `kind` | No | `string` | `Not declared` | exportedActivities (default), deepLinks or shortcuts. {"maxLength": 32} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `packageName` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `query` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "kind": {
      "description": "exportedActivities (default), deepLinks or shortcuts.",
      "type": "string",
      "maxLength": 32
    },
    "query": {
      "type": "string",
      "maxLength": 128
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_intent_typed

Send one explicit-component intent with typed extras (string/number/boolean/string-array, bounded). Owner-equivalent power: explicit command.intentTyped grant only, no bundle, denied to placed content; existing command.intent holders gain nothing. Flags are a closed allowlist (newTask, clearTop, singleTop); URI permission grants are never forwarded; components in Frecency's own package are refused; the target component must be exported.

Ordinary command: `intentTyped`. [Token scope definitions](token-permissions.md#intenttyped). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("intentTyped", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "intentTyped"}))`. Lua: set `request.type = "intentTyped"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `component` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 512} |
| `dataUri` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 2048} |
| `extras` | No | `object` | `Not declared` | At most 16 typed extras: string (<=4096), number, boolean, or string array (<=16 x 512). |
| `flags` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 3} |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["activity", "broadcast"], "maxLength": 64} |
| `mimeType` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "component": {
      "type": "string",
      "maxLength": 512
    },
    "kind": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "activity",
        "broadcast"
      ]
    },
    "dataUri": {
      "type": "string",
      "maxLength": 2048
    },
    "flags": {
      "maxItems": 3,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 32
      }
    },
    "action": {
      "type": "string",
      "maxLength": 256
    },
    "extras": {
      "description": "At most 16 typed extras: string (<=4096), number, boolean, or string array (<=16 x 512).",
      "type": "object"
    },
    "mimeType": {
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "kind",
    "component",
    "action"
  ]
}
```

## dikciz_job_cancel

Cancel queued work or request interruption of running work. Cancellation never rolls back side effects or guarantees that Android stopped an operation. Read jobStatus for the final outcome.

Ordinary command: `jobCancel`. [Token scope definitions](token-permissions.md#jobcancel). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("jobCancel", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "jobCancel"}))`. Lua: set `request.type = "jobCancel"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `jobId` | Yes | `string` | `Not declared` | Job ID from jobStart. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "jobId": {
      "description": "Job ID from jobStart.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "jobId"
  ]
}
```

## dikciz_job_start

Persist and run one ordinary Frecency command asynchronously. Required idempotencyKey prevents duplicate submissions. Results survive disconnect and process death; interrupted work is never replayed automatically. Poll jobStatus for the original complete response including permission recovery. Jobs cannot start other jobs or change remote authentication.

Ordinary command: `jobStart`. [Token scope definitions](token-permissions.md#jobstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("jobStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "jobStart"}))`. Lua: set `request.type = "jobStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `command` | Yes | `object` | `Not declared` | Full ordinary command with type and its fields, optionally autoRequestPermissions. |
| `idempotencyKey` | Yes | `string` | `Not declared` | Unique caller key; changed content with the same key conflicts. {"maxLength": 80} |
| `retentionHours` | No | `integer` | `168` | See the complete schema below. {"minimum": 1, "maximum": 720} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "idempotencyKey": {
      "description": "Unique caller key; changed content with the same key conflicts.",
      "type": "string",
      "maxLength": 80
    },
    "command": {
      "description": "Full ordinary command with type and its fields, optionally autoRequestPermissions.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "retentionHours": {
      "default": 168,
      "maximum": 720,
      "type": "integer",
      "minimum": 1
    }
  },
  "required": [
    "command",
    "idempotencyKey"
  ]
}
```

## dikciz_job_status

Read persisted job state and its full original command response. interrupted means outcome unknown after process loss. No automatic retry.

Ordinary command: `jobStatus`. [Token scope definitions](token-permissions.md#jobstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("jobStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "jobStatus"}))`. Lua: set `request.type = "jobStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `jobId` | Yes | `string` | `Not declared` | Job ID from jobStart. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "jobId": {
      "description": "Job ID from jobStart.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "jobId"
  ]
}
```

## dikciz_jobs_list

List retained job metadata newest first. Includes queued/running/completed/failed/cancelled/interrupted state and cancellation requests; results are read separately with jobStatus.

Ordinary command: `jobsList`. [Token scope definitions](token-permissions.md#jobslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("jobsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "jobsList"}))`. Lua: set `request.type = "jobsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_journey_control

Start a visible location recording or stop an exact journey ID. One recording, 64 saved journeys and 10000 points per journey. Starting requires location and notifications. Route history persists; it never messages contacts.

Ordinary command: `journeyControl`. [Token scope definitions](token-permissions.md#journeycontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("journeyControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "journeyControl"}))`. Lua: set `request.type = "journeyControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["start", "stop"], "minLength": 1, "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |
| `sampleIntervalMilliseconds` | No | `integer` | `10000` | See the complete schema below. {"minimum": 1000, "maximum": 60000} |
| `title` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 120} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "sampleIntervalMilliseconds": {
      "default": 10000,
      "maximum": 60000,
      "type": "integer",
      "minimum": 1000
    },
    "action": {
      "minLength": 1,
      "type": "string",
      "maxLength": 16,
      "enum": [
        "start",
        "stop"
      ]
    },
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "title": {
      "minLength": 1,
      "type": "string",
      "maxLength": 120
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_journey_delete

Delete a stopped journey and its route points. Requires confirm=true.

Ordinary command: `journeyDelete`. [Token scope definitions](token-permissions.md#journeydelete). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("journeyDelete", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "journeyDelete"}))`. Lua: set `request.type = "journeyDelete"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirm` | Yes | `boolean` | `Not declared` | See the complete schema below. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "type": "boolean"
    },
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "confirm"
  ]
}
```

## dikciz_journey_read

Read a bounded ordered page of real recorded route points and accuracy. Follow hasMore. No missing location is invented.

Ordinary command: `journeyRead`. [Token scope definitions](token-permissions.md#journeyread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("journeyRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "journeyRead"}))`. Lua: set `request.type = "journeyRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_journeys_list

Read paginated recorded journeys and interruption state.

Ordinary command: `journeysList`. [Token scope definitions](token-permissions.md#journeyslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("journeysList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "journeysList"}))`. Lua: set `request.type = "journeysList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_keep_awake

Hold a bounded keep-awake lease (max 1800 seconds, per-actor cap, visible notification, auto-expire, cleared on restart). Pass leaseId to renew your own lease. Explicit command.keepAwake grant only.

Ordinary command: `keepAwake`. [Token scope definitions](token-permissions.md#keepawake). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("keepAwake", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "keepAwake"}))`. Lua: set `request.type = "keepAwake"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `leaseId` | No | `string` | `Not declared` | Existing lease to renew. {"maxLength": 36} |
| `leaseSeconds` | No | `integer` | `300` | See the complete schema below. {"minimum": 1, "maximum": 1800} |
| `reason` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 120} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "reason": {
      "type": "string",
      "maxLength": 120
    },
    "leaseId": {
      "description": "Existing lease to renew.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "leaseSeconds": {
      "default": 300,
      "maximum": 1800,
      "type": "integer",
      "minimum": 1
    }
  },
  "required": []
}
```

## dikciz_keep_awake_release

Release one of your keep-awake leases early. Explicit command.keepAwakeRelease grant only.

Ordinary command: `keepAwakeRelease`. [Token scope definitions](token-permissions.md#keepawakerelease). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("keepAwakeRelease", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "keepAwakeRelease"}))`. Lua: set `request.type = "keepAwakeRelease"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `leaseId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "leaseId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "leaseId"
  ]
}
```

## dikciz_launch_app

Launch an explicit app widget by semantic ID.

Ordinary command: `launchApp`. [Token scope definitions](token-permissions.md#launchapp). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("launchApp", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "launchApp"}))`. Lua: set `request.type = "launchApp"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from dikciz_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "semanticId": {
      "description": "Stable Frecency semantic ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "semanticId"
  ]
}
```

## dikciz_launcher_catalogue

Read widget-library template packages (packageId, title, description, defaultSpan, heightMode), addable widget types, themes with the selected theme and its clean/modified/missing state, bundled/system/local font IDs and files, wallpaper files, and page/widget/title limits. Template source is not included; instantiate with dikciz_add_widget packageId.

Ordinary command: `launcherCatalogue`. [Token scope definitions](token-permissions.md#launchercatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("launcherCatalogue", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "launcherCatalogue"}))`. Lua: set `request.type = "launcherCatalogue"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_launcher_handoff

Acknowledge, release listener ownership and launch an installed Frecency release/debug package. Same-package requests do nothing. Verify the target after reconnecting; failed startup retries the original listener configuration.

Ordinary command: `launcherHandoff`. [Token scope definitions](token-permissions.md#launcherhandoff). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("launcherHandoff", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "launcherHandoff"}))`. Lua: set `request.type = "launcherHandoff"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `packageName` | Yes | `string` | `Not declared` | Installed Android package name. {"maxLength": 255} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "packageName": {
      "description": "Installed Android package name.",
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName"
  ]
}
```

## dikciz_launcher_logs_tail

Tail launcher logs, newest first, parsed and redacted at read time (auth URLs, signed-URL parameters, emails, phone numbers, tskey/JWT/bearer values and absolute paths are stripped). diagnostics.read. Filters: minLevel debug|info|warn|error, component exact, eventContains substring, since ISO instant.

Ordinary command: `launcherLogsTail`. [Token scope definitions](token-permissions.md#launcherlogstail). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("launcherLogsTail", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "launcherLogsTail"}))`. Lua: set `request.type = "launcherLogsTail"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `component` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `eventContains` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `maxBytes` | No | `integer` | `65536` | See the complete schema below. {"minimum": 4096, "maximum": 262144} |
| `maxLines` | No | `integer` | `100` | See the complete schema below. {"minimum": 1, "maximum": 500} |
| `minLevel` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 16} |
| `since` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "minLevel": {
      "type": "string",
      "maxLength": 16
    },
    "component": {
      "type": "string",
      "maxLength": 64
    },
    "maxLines": {
      "default": 100,
      "maximum": 500,
      "type": "integer",
      "minimum": 1
    },
    "maxBytes": {
      "default": 65536,
      "maximum": 262144,
      "type": "integer",
      "minimum": 4096
    },
    "eventContains": {
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "since": {
      "type": "string",
      "maxLength": 64
    }
  },
  "required": []
}
```

## dikciz_layout_apply

Apply 1 to 64 layout operations (pageCreate/pageDelete/pageRename/pageMove/pageLock/setHomePage, widgetAdd html/appGroup/scriptDashboard, widgetDelete/widgetPatch/widgetMove/widgetResize, gridSet, themeApply, selectPage) as one atomic save: in-memory transform, strict whole-result validation, mandatory expectedConfigRevision CAS (mismatch returns config_revision_conflict and saves nothing), one undo entry. dryRun returns the redacted diff against the CAS base and writes nothing. Any invalid operation saves nothing and names its index. Provider-widget add is excluded (owner bind approval is not atomic). Each operation is re-checked against its own command grant; needs explicit command.layoutApply or launcher.edit.v3.

Ordinary command: `layoutApply`. [Token scope definitions](token-permissions.md#layoutapply). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("layoutApply", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "layoutApply"}))`. Lua: set `request.type = "layoutApply"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `dryRun` | No | `boolean` | `Not declared` | Preview only: return diff, write nothing. Defaults to false. |
| `expectedConfigRevision` | Yes | `string` | `Not declared` | Mandatory CAS: structural configRevision the batch was planned against. {"maxLength": 128} |
| `operations` | Yes | `array` | `Not declared` | Layout operation objects, each {op, ...fields of the equivalent single command}. {"minItems": 1, "maxItems": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "operations": {
      "minItems": 1,
      "maxItems": 64,
      "description": "Layout operation objects, each {op, ...fields of the equivalent single command}.",
      "type": "array",
      "items": {
        "type": "object"
      }
    },
    "dryRun": {
      "description": "Preview only: return diff, write nothing. Defaults to false.",
      "type": "boolean"
    },
    "expectedConfigRevision": {
      "description": "Mandatory CAS: structural configRevision the batch was planned against.",
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "operations",
    "expectedConfigRevision"
  ]
}
```

## dikciz_lifecycle_get

Owner-only lifecycle administration read: update source, backup target/schedule, heartbeat, watch packages, token policy, sync record, dormant epoch and suspended holders, with revision CAS value. Secrets are reported as configured booleans only; no credential, passphrase or wrapped value is returned. Explicit grants are inert.

Ordinary command: `lifecycleGet`. [Token scope definitions](token-permissions.md#lifecycleget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("lifecycleGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "lifecycleGet"}))`. Lua: set `request.type = "lifecycleGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_lifecycle_status

Lifecycle health: listener state, watchdog last check/restarts/degraded, config/journal state, update-check record, backup schedule last/next run, sync relationship summary and token expiry counts. Scoped callers see configured booleans and states, never target paths, URLs or credentials. Needs lifecycle.read or explicit grant.

Ordinary command: `lifecycleStatus`. [Token scope definitions](token-permissions.md#lifecyclestatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("lifecycleStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "lifecycleStatus"}))`. Lua: set `request.type = "lifecycleStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_lifecycle_update

Owner-only lifecycle administration (sensitive admin; owner token allowed). updateSource, backupTarget (folder under shared storage outside the config tree, or https base URL with optional username/password), backupPassphrase (Keystore-wrapped opt-in for scheduled backups; empty string clears), backupSchedule, heartbeat (https URL + token), watchPackages and tokenPolicy are admin; reaffirmHolders and reset are phone-only enrolment acts. Material configuration bumps the dormant epoch: pre-existing scoped/script lifecycle holders suspend until phone reaffirmation. expectedRevision CAS from lifecycleGet. No credential is stored in config; passwords/tokens/passphrases are Keystore-wrapped in private state and never returned.

Ordinary command: `lifecycleUpdate`. [Token scope definitions](token-permissions.md#lifecycleupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("lifecycleUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "lifecycleUpdate"}))`. Lua: set `request.type = "lifecycleUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `backupPassphrase` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |
| `backupSchedule` | No | `object` | `Not declared` | {enabled, intervalHours, retention} |
| `backupTarget` | No | `object` | `Not declared` | {kind: folder\|https\|"", folderPath?, baseUrl?, username?, password?} |
| `expectedRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `fieldClass` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 16} |
| `heartbeat` | No | `object` | `Not declared` | {enabled, url, token?, intervalMinutes} |
| `reaffirmHolders` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 256} |
| `reset` | No | `boolean` | `Not declared` | See the complete schema below. |
| `tokenPolicy` | No | `object` | `Not declared` | {expiryWarningDays, rotationAgeDays} |
| `updateSource` | No | `object` | `Not declared` | {kind: github\|manifest\|"", url, checkIntervalHours?} |
| `watchPackages` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "backupSchedule": {
      "description": "{enabled, intervalHours, retention}",
      "type": "object"
    },
    "tokenPolicy": {
      "description": "{expiryWarningDays, rotationAgeDays}",
      "type": "object"
    },
    "backupTarget": {
      "description": "{kind: folder|https|\"\", folderPath?, baseUrl?, username?, password?}",
      "type": "object"
    },
    "updateSource": {
      "description": "{kind: github|manifest|\"\", url, checkIntervalHours?}",
      "type": "object"
    },
    "watchPackages": {
      "maxItems": 64,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 256
      }
    },
    "heartbeat": {
      "description": "{enabled, url, token?, intervalMinutes}",
      "type": "object"
    },
    "reaffirmHolders": {
      "maxItems": 256,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 160
      }
    },
    "backupPassphrase": {
      "type": "string",
      "maxLength": 1024
    },
    "reset": {
      "type": "boolean"
    },
    "expectedRevision": {
      "type": "string",
      "maxLength": 128
    },
    "fieldClass": {
      "type": "string",
      "maxLength": 16
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_limits_get

Read launcher resource limits with the config revision. launcher.read.v5. Works in safe mode.

Ordinary command: `limitsGet`. [Token scope definitions](token-permissions.md#limitsget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("limitsGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "limitsGet"}))`. Lua: set `request.type = "limitsGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_limits_set

Update launcher resource limits. Sensitive and owner-only: explicit grants are inert for scoped tokens. fields: maxConfigBytes, maxComponentCharacters, maxHtmlWidgetDocumentBytes, maxHtmlWidgetsPerPage, maxIdentifierCharacters, maxPages, maxTextCharacters, maxTitleCharacters, maxWidgetsPerPage. Whole-config validation applies, so existing content must still fit. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `limitsSet`. [Token scope definitions](token-permissions.md#limitsset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("limitsSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "limitsSet"}))`. Lua: set `request.type = "limitsSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `fields` | Yes | `object` | `Not declared` | Partial limits fields; unknown keys rejected. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "fields": {
      "description": "Partial limits fields; unknown keys rejected.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "fields"
  ]
}
```

## dikciz_listener_heal

Manually rebind both control listeners to the configured address/ports (never widening the bind, auth interlock unchanged) and return listener health. The watchdog already heals automatically with bounded backoff and a crash-loop degraded state; this is the explicit retry. Explicit grant only.

Ordinary command: `listenerHeal`. [Token scope definitions](token-permissions.md#listenerheal). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("listenerHeal", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "listenerHeal"}))`. Lua: set `request.type = "listenerHeal"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_listener_keepalive_get

Read whether the foreground-service keepalive that holds Frecency at foreground importance for the MCP and WebSocket listeners is enabled, whether it is running, and whether the listeners themselves are up. The keepalive only protects the process; the listeners live in the home activity.

Ordinary command: `listenerKeepaliveGet`. [Token scope definitions](token-permissions.md#listenerkeepaliveget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("listenerKeepaliveGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "listenerKeepaliveGet"}))`. Lua: set `request.type = "listenerKeepaliveGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_listener_keepalive_set

Enable or disable the foreground-service keepalive (ongoing notification) that keeps the MCP and WebSocket listeners reachable while other apps are foreground. Disabling stops the service immediately and persists; Android may then kill the listeners until Home is reopened. Enabling starts it while the listeners are up. Also available in control settings and from the notification Stop action.

Ordinary command: `listenerKeepaliveSet`. [Token scope definitions](token-permissions.md#listenerkeepaliveset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("listenerKeepaliveSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "listenerKeepaliveSet"}))`. Lua: set `request.type = "listenerKeepaliveSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `enabled` | Yes | `boolean` | `Not declared` | True to keep the listeners reachable in the background, false to opt out. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "enabled": {
      "description": "True to keep the listeners reachable in the background, false to opt out.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "enabled"
  ]
}
```

## dikciz_listener_status

Control listener status: configured vs applied vs live accepting per plane (websocket/mcp/http), bind refusal for non-loopback, keepalive, watchdog and remote-auth booleans. No file paths. diagnostics.read; works in safe mode.

Ordinary command: `listenerStatus`. [Token scope definitions](token-permissions.md#listenerstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("listenerStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "listenerStatus"}))`. Lua: set `request.type = "listenerStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_location_get

Read a recent permitted location or wait for a bounded new fix. Returns age, accuracy and source. timeoutMilliseconds=0 reads cache only; unavailable is explicit.

Ordinary command: `locationGet`. [Token scope definitions](token-permissions.md#locationget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("locationGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "locationGet"}))`. Lua: set `request.type = "locationGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `maxAgeMilliseconds` | No | `integer` | `300000` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `timeoutMilliseconds` | No | `integer` | `10000` | See the complete schema below. {"minimum": 0, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "maxAgeMilliseconds": {
      "default": 300000,
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "timeoutMilliseconds": {
      "default": 10000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_logging_get

Read launcher logging configuration (level, retention, size cap, script-error notification policy) with the config revision. launcher.read.v5. Works in safe mode.

Ordinary command: `loggingGet`. [Token scope definitions](token-permissions.md#loggingget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("loggingGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "loggingGet"}))`. Lua: set `request.type = "loggingGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_logging_set

Update launcher logging configuration. launcher.edit.v6. fields: level debug|info|warn|error, retentionDays 1..90, maxTotalBytes 65536..134217728, notifyOnScriptError, scriptErrorNotificationMinimumIntervalMilliseconds 10000..3600000. Hard caps are enforced server-side. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `loggingSet`. [Token scope definitions](token-permissions.md#loggingset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("loggingSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "loggingSet"}))`. Lua: set `request.type = "loggingSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `fields` | Yes | `object` | `Not declared` | Partial logging fields; unknown keys rejected. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "fields": {
      "description": "Partial logging fields; unknown keys rejected.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "fields"
  ]
}
```

## dikciz_long_press

Long press one semantic ID.

Ordinary command: `longPress`. [Token scope definitions](token-permissions.md#longpress). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("longPress", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "longPress"}))`. Lua: set `request.type = "longPress"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from dikciz_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "semanticId": {
      "description": "Stable Frecency semantic ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "semanticId"
  ]
}
```

## dikciz_media_control

Control one media session (play, pause, playPause, skipNext, skipPrevious, seekTo) for a media-allowed app. Explicit per-command selector grant only; media.read does not include control. Requires Android listener access, the phone-only notification gate and the app in mediaAllowedApps.

Ordinary command: `mediaControl`. [Token scope definitions](token-permissions.md#mediacontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("mediaControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "mediaControl"}))`. Lua: set `request.type = "mediaControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `command` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["play", "pause", "playPause", "skipNext", "skipPrevious", "seekTo"], "maxLength": 64} |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `positionMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 86400000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "positionMilliseconds": {
      "maximum": 86400000,
      "type": "integer",
      "minimum": 0
    },
    "command": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "play",
        "pause",
        "playPause",
        "skipNext",
        "skipPrevious",
        "seekTo"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName",
    "command"
  ]
}
```

## dikciz_media_sessions_list

Read current media sessions, playback state and bounded metadata through granted notification-listener access.

Ordinary command: `mediaSessionsList`. [Token scope definitions](token-permissions.md#mediasessionslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("mediaSessionsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "mediaSessionsList"}))`. Lua: set `request.type = "mediaSessionsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_microphone_record

Record microphone audio to an AAC M4A file and return its path for fileRead/download. durationMilliseconds defaults to 3000. Requires microphone access and Android foreground eligibility. This is not cellular call capture.

Ordinary command: `microphoneRecord`. [Token scope definitions](token-permissions.md#microphonerecord). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("microphoneRecord", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "microphoneRecord"}))`. Lua: set `request.type = "microphoneRecord"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `durationMilliseconds` | No | `integer` | `3000` | See the complete schema below. {"minimum": 1000, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "durationMilliseconds": {
      "default": 3000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1000
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_microphone_session

Start, inspect, stop or cancel one process-owned microphone recording. Requires foreground microphone access. Saved M4A is reported only after successful finalization. Cancellation/failure removes incomplete output. Shares ownership with microphoneRecord. Not call audio or a background recording service.

Ordinary command: `microphoneSession`. [Token scope definitions](token-permissions.md#microphonesession). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("microphoneSession", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "microphoneSession"}))`. Lua: set `request.type = "microphoneSession"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["start", "status", "stop", "cancel"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `bitRate` | No | `integer` | `128000` | See the complete schema below. {"minimum": 8000, "maximum": 320000} |
| `channels` | No | `integer` | `1` | See the complete schema below. {"minimum": 1, "maximum": 2} |
| `inputDeviceId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `maximumBytes` | No | `integer` | `67108864` | See the complete schema below. {"minimum": 4096, "maximum": 1073741824} |
| `maximumDurationMilliseconds` | No | `integer` | `60000` | See the complete schema below. {"minimum": 1, "maximum": 86400000} |
| `sampleRateHz` | No | `integer` | `44100` | See the complete schema below. {"enum": [8000, 16000, 22050, 44100, 48000]} |
| `sessionId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "inputDeviceId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "channels": {
      "default": 1,
      "maximum": 2,
      "type": "integer",
      "minimum": 1
    },
    "sampleRateHz": {
      "default": 44100,
      "type": "integer",
      "enum": [
        8000,
        16000,
        22050,
        44100,
        48000
      ]
    },
    "bitRate": {
      "default": 128000,
      "maximum": 320000,
      "type": "integer",
      "minimum": 8000
    },
    "maximumBytes": {
      "default": 67108864,
      "maximum": 1073741824,
      "type": "integer",
      "minimum": 4096
    },
    "maximumDurationMilliseconds": {
      "default": 60000,
      "maximum": 86400000,
      "type": "integer",
      "minimum": 1
    },
    "action": {
      "type": "string",
      "enum": [
        "start",
        "status",
        "stop",
        "cancel"
      ],
      "maxLength": 16
    },
    "sessionId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_microphone_stream_forget

Release retained audio and metadata for one terminal stream. Active or unconfirmed hardware cleanup is refused.

Ordinary command: `microphoneStreamForget`. [Token scope definitions](token-permissions.md#microphonestreamforget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("microphoneStreamForget", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "microphoneStreamForget"}))`. Lua: set `request.type = "microphoneStreamForget"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_microphone_stream_read

Read whole PCM chunks and terminal events after cursor. Save nextCursor, drain hasMore and inspect historyGap/lostEvents. Format and monotonic timing metadata accompany actual AudioRecord samples. Optional bounded long polling works across every ordinary binding.

Ordinary command: `microphoneStreamRead`. [Token scope definitions](token-permissions.md#microphonestreamread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("microphoneStreamRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "microphoneStreamRead"}))`. Lua: set `request.type = "microphoneStreamRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cursor` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 9007199254740991} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `waitMilliseconds` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 30000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cursor": {
      "default": 0,
      "maximum": 9007199254740991,
      "type": "integer",
      "minimum": 0
    },
    "waitMilliseconds": {
      "default": 0,
      "maximum": 30000,
      "type": "integer",
      "minimum": 0
    },
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_microphone_stream_start

Start actual microphone PCM16 little-endian capture with a dedicated Android foreground service and Stop notification. Start requires foreground eligibility and microphone access; recording can continue in the background. Replay survives client disconnect, not process death. Microphone ownership is shared with recording, recognition and video. No cellular call audio.

Ordinary command: `microphoneStreamStart`. [Token scope definitions](token-permissions.md#microphonestreamstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("microphoneStreamStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "microphoneStreamStart"}))`. Lua: set `request.type = "microphoneStreamStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `bufferBytes` | No | `integer` | `2097152` | See the complete schema below. {"minimum": 65536, "maximum": 8388608} |
| `channels` | No | `integer` | `1` | See the complete schema below. {"minimum": 1, "maximum": 2} |
| `chunkMilliseconds` | No | `integer` | `100` | See the complete schema below. {"minimum": 20, "maximum": 1000} |
| `inputDeviceId` | No | `integer` | `Not declared` | Preferred audio input ID from audioDevices; inspect the actual routed input. {"minimum": 0, "maximum": 2147483647} |
| `maximumDurationMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 100, "maximum": 2147483647} |
| `maximumEvents` | No | `integer` | `1024` | See the complete schema below. {"minimum": 1, "maximum": 4096} |
| `retentionMinutes` | No | `integer` | `60` | See the complete schema below. {"minimum": 1, "maximum": 1440} |
| `sampleRateHz` | No | `integer` | `16000` | See the complete schema below. {"minimum": 4000, "maximum": 192000} |
| `startupTimeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "inputDeviceId": {
      "maximum": 2147483647,
      "description": "Preferred audio input ID from audioDevices; inspect the actual routed input.",
      "type": "integer",
      "minimum": 0
    },
    "channels": {
      "default": 1,
      "maximum": 2,
      "type": "integer",
      "minimum": 1
    },
    "maximumEvents": {
      "default": 1024,
      "maximum": 4096,
      "type": "integer",
      "minimum": 1
    },
    "sampleRateHz": {
      "default": 16000,
      "maximum": 192000,
      "type": "integer",
      "minimum": 4000
    },
    "chunkMilliseconds": {
      "default": 100,
      "maximum": 1000,
      "type": "integer",
      "minimum": 20
    },
    "maximumDurationMilliseconds": {
      "default": 30000,
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 100
    },
    "bufferBytes": {
      "default": 2097152,
      "maximum": 8388608,
      "type": "integer",
      "minimum": 65536
    },
    "retentionMinutes": {
      "default": 60,
      "maximum": 1440,
      "type": "integer",
      "minimum": 1
    },
    "startupTimeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_microphone_stream_stop

Request microphone-stream stop. Poll read/list until terminal and hardwareReleaseConfirmed. Does not discard retained audio.

Ordinary command: `microphoneStreamStop`. [Token scope definitions](token-permissions.md#microphonestreamstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("microphoneStreamStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "microphoneStreamStop"}))`. Lua: set `request.type = "microphoneStreamStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_microphone_streams_list

Page process-owned microphone-stream metadata without returning audio. Follow hasMore. Process death loses these records.

Ordinary command: `microphoneStreamsList`. [Token scope definitions](token-permissions.md#microphonestreamslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("microphoneStreamsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "microphoneStreamsList"}))`. Lua: set `request.type = "microphoneStreamsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_muse_open

Open Muse (launch), or share text to Muse's exported SEND handler / PROCESS_TEXT handler when one exists, falling back to a plain launch with the fallback reported. Requires the Muse bridge enabled on the phone. Explicit command.museOpen grant only; scripts need commandMuse.

Ordinary command: `museOpen`. [Token scope definitions](token-permissions.md#museopen). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("museOpen", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "museOpen"}))`. Lua: set `request.type = "museOpen"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["launch", "shareText", "processText"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `text` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "launch",
        "shareText",
        "processText"
      ]
    },
    "text": {
      "type": "string",
      "maxLength": 8192
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_muse_status

Muse app presence as verified at runtime: installed, version, launchable, exported SEND/PROCESS_TEXT handlers in the Muse package, bridge enabled. No Muse API is assumed; deep links are not invented. Explicit command.museStatus grant only.

Ordinary command: `museStatus`. [Token scope definitions](token-permissions.md#musestatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("museStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "museStatus"}))`. Lua: set `request.type = "museStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_nas_backup_run

Create an encrypted backup archive and write it to the owner-configured NAS target (synced folder or https PUT/WebDAV), verify by sha256 read-back, and apply retention within the target folder and filename pattern only. Uses the phone-opted-in Keystore-wrapped passphrase, or a caller passphrase for this run. dryRun validates configuration without writing. Explicit grant only; target/credentials are phone-configured.

Ordinary command: `nasBackupRun`. [Token scope definitions](token-permissions.md#nasbackuprun). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("nasBackupRun", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "nasBackupRun"}))`. Lua: set `request.type = "nasBackupRun"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dryRun` | No | `boolean` | `Not declared` | See the complete schema below. |
| `passphrase` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dryRun": {
      "type": "boolean"
    },
    "passphrase": {
      "type": "string",
      "maxLength": 1024
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_native_data_status

Discover direct Android data resources, columns, operations and permission state. No UI automation or root.

Ordinary command: `nativeDataStatus`. [Token scope definitions](token-permissions.md#nativedatastatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("nativeDataStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "nativeDataStatus"}))`. Lua: set `request.type = "nativeDataStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_nfc_read

Wait for a presented NFC tag and read its NDEF bytes and technology inventory. Open and unlock Frecency. No tag/hardware/timeout are explicit. Reader mode and tag connections are released.

Ordinary command: `nfcRead`. [Token scope definitions](token-permissions.md#nfcread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("nfcRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "nfcRead"}))`. Lua: set `request.type = "nfcRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedTagIdBase64` | No | `string` | `Not declared` | Optional exact tag ID from nfcRead. Other tags are ignored until the deadline. Tag IDs are not authentication credentials. {"maxLength": 88} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "expectedTagIdBase64": {
      "description": "Optional exact tag ID from nfcRead. Other tags are ignored until the deadline. Tag IDs are not authentication credentials.",
      "type": "string",
      "maxLength": 88
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_nfc_status

Read NFC adapter availability and enabled state without changing it.

Ordinary command: `nfcStatus`. [Token scope definitions](token-permissions.md#nfcstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("nfcStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "nfcStatus"}))`. Lua: set `request.type = "nfcStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_nfc_transceive

Perform one raw command/response on a presented tag using an explicit supported technology. Device-specific bytes may modify a tag. Android technology restrictions apply. Connections close after this request.

Ordinary command: `nfcTransceive`. [Token scope definitions](token-permissions.md#nfctransceive). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("nfcTransceive", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "nfcTransceive"}))`. Lua: set `request.type = "nfcTransceive"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dataBase64` | Yes | `string` | `Not declared` | Base64 bytes, at most 32768 decoded bytes. {"maxLength": 43692} |
| `expectedTagIdBase64` | No | `string` | `Not declared` | Optional exact tag ID from nfcRead. Other tags are ignored until the deadline. Tag IDs are not authentication credentials. {"maxLength": 88} |
| `ioTimeoutMilliseconds` | No | `integer` | `5000` | See the complete schema below. {"minimum": 1, "maximum": 60000} |
| `technology` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["IsoDep", "NfcA", "NfcB", "NfcF", "NfcV", "MifareClassic", "MifareUltralight"], "maxLength": 32} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dataBase64": {
      "description": "Base64 bytes, at most 32768 decoded bytes.",
      "type": "string",
      "maxLength": 43692
    },
    "ioTimeoutMilliseconds": {
      "default": 5000,
      "maximum": 60000,
      "type": "integer",
      "minimum": 1
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "technology": {
      "type": "string",
      "enum": [
        "IsoDep",
        "NfcA",
        "NfcB",
        "NfcF",
        "NfcV",
        "MifareClassic",
        "MifareUltralight"
      ],
      "maxLength": 32
    },
    "expectedTagIdBase64": {
      "description": "Optional exact tag ID from nfcRead. Other tags are ignored until the deadline. Tag IDs are not authentication credentials.",
      "type": "string",
      "maxLength": 88
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "technology",
    "dataBase64"
  ]
}
```

## dikciz_nfc_write

Wait for a tag and write a validated NDEF message. format=true explicitly permits formatting an unformatted compatible tag. Read-back verification is reported. Open/unlock Frecency and present the intended tag; writes may have partial effects.

Ordinary command: `nfcWrite`. [Token scope definitions](token-permissions.md#nfcwrite). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("nfcWrite", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "nfcWrite"}))`. Lua: set `request.type = "nfcWrite"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dataBase64` | Yes | `string` | `Not declared` | Base64 bytes, at most 32768 decoded bytes. {"maxLength": 43692} |
| `expectedTagIdBase64` | No | `string` | `Not declared` | Optional exact tag ID from nfcRead. Other tags are ignored until the deadline. Tag IDs are not authentication credentials. {"maxLength": 88} |
| `format` | No | `boolean` | `false` | See the complete schema below. |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dataBase64": {
      "description": "Base64 bytes, at most 32768 decoded bytes.",
      "type": "string",
      "maxLength": 43692
    },
    "format": {
      "default": false,
      "type": "boolean"
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "expectedTagIdBase64": {
      "description": "Optional exact tag ID from nfcRead. Other tags are ignored until the deadline. Tag IDs are not authentication credentials.",
      "type": "string",
      "maxLength": 88
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "dataBase64"
  ]
}
```

## dikciz_notification_manage

Dismiss or snooze an active notification, or submit a free-form inline reply (messaging: the reply is sent as the owner) through a short-lived bound action token from notificationsList.actions. Dismiss/snooze require the app to be action-allowed and reply requires it to be reply-allowed in the private per-app notification policy, plus the phone-only second gate; Android listener access alone is not sufficient. Submission does not confirm remote delivery.

Ordinary command: `notificationManage`. [Token scope definitions](token-permissions.md#notificationmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("notificationManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "notificationManage"}))`. Lua: set `request.type = "notificationManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | dismiss, snooze or reply. {"enum": ["dismiss", "snooze", "reply"], "maxLength": 16} |
| `actionToken` | No | `string` | `Not declared` | Single-use action token supporting inline reply; reply only. {"maxLength": 128} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `durationMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1000, "maximum": 604800000} |
| `notificationKey` | No | `string` | `Not declared` | Exact key from notificationsList; dismiss/snooze only. {"maxLength": 4096} |
| `text` | No | `string` | `Not declared` | Nonblank reply text; reply only. {"maxLength": 4096} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "notificationKey": {
      "description": "Exact key from notificationsList; dismiss/snooze only.",
      "type": "string",
      "maxLength": 4096
    },
    "durationMilliseconds": {
      "maximum": 604800000,
      "type": "integer",
      "minimum": 1000
    },
    "action": {
      "description": "dismiss, snooze or reply.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "dismiss",
        "snooze",
        "reply"
      ]
    },
    "actionToken": {
      "description": "Single-use action token supporting inline reply; reply only.",
      "type": "string",
      "maxLength": 128
    },
    "text": {
      "description": "Nonblank reply text; reply only.",
      "type": "string",
      "maxLength": 4096
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_notifications_important

Narrow important-notifications projection: policy-filtered (metadata-only by default, full only for owner-opted apps, hidden apps excluded), no action tokens. Placed widgets may call it only when their widget address is owner-enrolled in Privileged settings; other actors need the explicit command.notificationsImportant grant. Requires the phone-only notification gate.

Ordinary command: `notificationsImportant`. [Token scope definitions](token-permissions.md#notificationsimportant). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("notificationsImportant", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "notificationsImportant"}))`. Lua: set `request.type = "notificationsImportant"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 50} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "limit": {
      "maximum": 50,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_notifications_list

Read current notifications directly through the enabled notification listener, including bounded text and short-lived action tokens.

Ordinary command: `notificationsList`. [Token scope definitions](token-permissions.md#notificationslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("notificationsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "notificationsList"}))`. Lua: set `request.type = "notificationsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_open_automation_setup

Open the native Frecency Automation access sheet so the phone owner can grant the Android access a denied action needs.

Ordinary command: `openAutomationSetup`. [Token scope definitions](token-permissions.md#openautomationsetup). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("openAutomationSetup", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "openAutomationSetup"}))`. Lua: set `request.type = "openAutomationSetup"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_own_shortcuts_publish

Publish Frecency's own dynamic shortcuts (closed kinds: home, drawer, askMuse, shareInbox, bridges) or clear them with an empty list. Owner-only and non-delegable. Shortcut intents carry only the closed kind; no caller text or arbitrary component can ride a published shortcut.

Ordinary command: `ownShortcutsPublish`. [Token scope definitions](token-permissions.md#ownshortcutspublish). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("ownShortcutsPublish", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "ownShortcutsPublish"}))`. Lua: set `request.type = "ownShortcutsPublish"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `shortcuts` | Yes | `array` | `Not declared` | See the complete schema below. {"maxItems": 8} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "shortcuts": {
      "maxItems": 8,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "kind": {
            "type": "string",
            "maxLength": 64,
            "enum": [
              "home",
              "drawer",
              "askMuse",
              "shareInbox",
              "bridges"
            ]
          },
          "id": {
            "type": "string",
            "maxLength": 64
          },
          "label": {
            "type": "string",
            "maxLength": 48
          }
        },
        "required": [
          "id",
          "kind",
          "label"
        ]
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "shortcuts"
  ]
}
```

## dikciz_package_info

Read installed version and launch component through Android PackageManager without shell privileges.

Ordinary command: `packageInfo`. [Token scope definitions](token-permissions.md#packageinfo). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("packageInfo", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "packageInfo"}))`. Lua: set `request.type = "packageInfo"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `packageName` | Yes | `string` | `Not declared` | Installed Android package name. {"maxLength": 255} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "packageName": {
      "description": "Installed Android package name.",
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName"
  ]
}
```

## dikciz_packages_watch

Watched sideloaded packages: installed state, versionName/versionCode, baseline versionCode recorded when the watch was set, and changedSinceBaseline. Play pending updates have no general API and are not scraped; packageChanged journal events fire on actual updates.

Ordinary command: `packagesWatch`. [Token scope definitions](token-permissions.md#packageswatch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("packagesWatch", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "packagesWatch"}))`. Lua: set `request.type = "packagesWatch"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_page_manage

Page structure management. action create: optional pageId reference page (default selected), title, axis horizontal|vertical (default horizontal) and side before|after (default after); the new empty page is selected. delete: pageId and confirm true; refuses the last page, a locked page, or a page containing a locked widget; widgets on the page are deleted with it. rename: pageId and title. move: pageId and direction left|right|up|down, swapping with the neighbouring page. lock: pageId and locked. setHome: pageId. Locked pages refuse rename, move and delete. Blocked in safe mode. Returns the page record with address, position, lock, home/selected state and counts. Page moves change widget addresses; rediscover them with dikciz_home_get.

Ordinary command: `pageManage`. [Token scope definitions](token-permissions.md#pagemanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("pageManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "pageManage"}))`. Lua: set `request.type = "pageManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | One of create, delete, rename, move, lock, or setHome. {"enum": ["create", "delete", "rename", "move", "lock", "setHome"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `axis` | No | `string` | `Not declared` | pageManage create axis: horizontal or vertical. Defaults to horizontal. {"maxLength": 32} |
| `confirm` | No | `boolean` | `Not declared` | Must be true for destructive actions (page/widget delete, replacing a library package). |
| `direction` | No | `string` | `Not declared` | pageManage move direction: left, right, up, or down. {"maxLength": 32} |
| `locked` | No | `boolean` | `Not declared` | New lock state. Required for pageManage lock; optional patch field for widgetManage. |
| `pageId` | No | `string` | `Not declared` | Stable Frecency page ID from dikciz_snapshot. {"maxLength": 256} |
| `side` | No | `string` | `Not declared` | pageManage create side: before or after the rail extremity. Defaults to after. {"maxLength": 32} |
| `title` | No | `string` | `Not declared` | Optional appGroup label. Omit it to use the default label. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "description": "Must be true for destructive actions (page/widget delete, replacing a library package).",
      "type": "boolean"
    },
    "side": {
      "description": "pageManage create side: before or after the rail extremity. Defaults to after.",
      "type": "string",
      "maxLength": 32
    },
    "action": {
      "description": "One of create, delete, rename, move, lock, or setHome.",
      "type": "string",
      "maxLength": 32,
      "enum": [
        "create",
        "delete",
        "rename",
        "move",
        "lock",
        "setHome"
      ]
    },
    "pageId": {
      "description": "Stable Frecency page ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "title": {
      "description": "Optional appGroup label. Omit it to use the default label.",
      "type": "string",
      "maxLength": 8192
    },
    "axis": {
      "description": "pageManage create axis: horizontal or vertical. Defaults to horizontal.",
      "type": "string",
      "maxLength": 32
    },
    "locked": {
      "description": "New lock state. Required for pageManage lock; optional patch field for widgetManage.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "direction": {
      "description": "pageManage move direction: left, right, up, or down.",
      "type": "string",
      "maxLength": 32
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_playbook_activate

Owner-only activation administration: activate pins the exact current revision in private storage so it may run, deactivate removes the pin, resetRunState clears this playbook's run/idempotency records. Explicit command.playbookActivate grants are inert for scoped tokens and scripts; activation is an owner act (phone UI or owner token).

Ordinary command: `playbookActivate`. [Token scope definitions](token-permissions.md#playbookactivate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookActivate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookActivate"}))`. Lua: set `request.type = "playbookActivate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["activate", "deactivate", "resetRunState"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedRevision` | No | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "activate",
        "deactivate",
        "resetRunState"
      ]
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "action"
  ]
}
```

## dikciz_playbook_delete

Delete one playbook definition with expectedRevision CAS. Run records are retained. Explicit command.playbookDelete grant only.

Ordinary command: `playbookDelete`. [Token scope definitions](token-permissions.md#playbookdelete). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookDelete", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookDelete"}))`. Lua: set `request.type = "playbookDelete"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedRevision` | Yes | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "expectedRevision"
  ]
}
```

## dikciz_playbook_read

Read one playbook definition document with its revision and activation state. Needs playbooks.read or the explicit command.playbookRead grant.

Ordinary command: `playbookRead`. [Token scope definitions](token-permissions.md#playbookread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookRead"}))`. Lua: set `request.type = "playbookRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_playbook_rollback

Roll back one recorded run: execute its completed steps' rollback actions in reverse through the full pipeline, verified against each step's from-state where detectable. Resumable and idempotent: already-rolled-back steps are skipped. dryRun reports the plan only. Needs explicit command.playbookRollback plus the rollback inner grants.

Ordinary command: `playbookRollback`. [Token scope definitions](token-permissions.md#playbookrollback). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookRollback", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookRollback"}))`. Lua: set `request.type = "playbookRollback"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dryRun` | No | `boolean` | `false` | Plan only; execute nothing. |
| `runId` | Yes | `string` | `Not declared` | Run id from playbookRuns. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dryRun": {
      "default": false,
      "description": "Plan only; execute nothing.",
      "type": "boolean"
    },
    "runId": {
      "description": "Run id from playbookRuns.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "runId"
  ]
}
```

## dikciz_playbook_run

Run one owner-activated playbook as a verified multi-step workflow: detect state before each step (unknown state aborts, never guesses), dispatch each allowlisted inner action through the full grant/policy/presence pipeline under your actor, poll its postcondition, honour retryOnce/goto failure policies, bounded steps and time. dryRun validates, detects the current state and reports planned transitions plus per-action grant checks without acting (works inactive and in safe mode). idempotencyKey makes retries safe. rollbackOnFailure runs recorded rollback actions in reverse after a failure. Needs explicit command.playbookRun plus every inner action and detection read grant; no bundle includes running.

Ordinary command: `playbookRun`. [Token scope definitions](token-permissions.md#playbookrun). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookRun", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookRun"}))`. Lua: set `request.type = "playbookRun"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dryRun` | No | `boolean` | `false` | Plan only; execute nothing. |
| `expectedRevision` | No | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |
| `idempotencyKey` | No | `string` | `Not declared` | Caller idempotency key: replaying the same key with the same arguments returns the recorded run instead of re-executing; the same key with different arguments conflicts. {"maxLength": 80} |
| `inputs` | No | `object` | `Not declared` | Typed input values by declared name; substituted into action request text fields only. |
| `rollbackOnFailure` | No | `boolean` | `false` | On failure, run completed steps' rollback actions in reverse. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "rollbackOnFailure": {
      "default": false,
      "description": "On failure, run completed steps' rollback actions in reverse.",
      "type": "boolean"
    },
    "dryRun": {
      "default": false,
      "description": "Plan only; execute nothing.",
      "type": "boolean"
    },
    "inputs": {
      "description": "Typed input values by declared name; substituted into action request text fields only.",
      "type": "object"
    },
    "idempotencyKey": {
      "description": "Caller idempotency key: replaying the same key with the same arguments returns the recorded run instead of re-executing; the same key with different arguments conflicts.",
      "type": "string",
      "maxLength": 80
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_playbook_runs

List recorded playbook/machine runs (newest first) or read one by runId: state, revision, per-step outcomes and rollback availability. Scoped actors see only their own runs. Explicit command.playbookRuns grant only. Works in safe mode.

Ordinary command: `playbookRuns`. [Token scope definitions](token-permissions.md#playbookruns). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookRuns", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookRuns"}))`. Lua: set `request.type = "playbookRuns"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | No | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 100} |
| `runId` | No | `string` | `Not declared` | One run id to read in full. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "limit": {
      "maximum": 100,
      "type": "integer",
      "minimum": 1
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "runId": {
      "description": "One run id to read in full.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_playbook_save

Save (create or replace) one playbook definition with expectedRevision CAS (empty string creates only). Saving never activates: a changed revision is inactive until the owner activates it on the phone or with an owner playbookActivate. Explicit command.playbookSave grant only; no bundle includes authoring.

Ordinary command: `playbookSave`. [Token scope definitions](token-permissions.md#playbooksave). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookSave", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookSave"}))`. Lua: set `request.type = "playbookSave"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `document` | Yes | `object` | `Not declared` | Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs. |
| `expectedRevision` | Yes | `string` | `Not declared` | SHA-256 revision from list/read; empty string means create only. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "document": {
      "description": "Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs.",
      "type": "object"
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "expectedRevision": {
      "description": "SHA-256 revision from list/read; empty string means create only.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "document",
    "expectedRevision"
  ]
}
```

## dikciz_playbook_validate

Dry-run validate a playbook document (or a stored id): strict schema, closed action allowlist, state reachability, input placeholders. Writes nothing, activates nothing. Needs playbooks.read or the explicit command.playbookValidate grant. Works in safe mode.

Ordinary command: `playbookValidate`. [Token scope definitions](token-permissions.md#playbookvalidate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbookValidate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbookValidate"}))`. Lua: set `request.type = "playbookValidate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `document` | No | `object` | `Not declared` | Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs. |
| `id` | No | `string` | `Not declared` | Definition id: lowercase kebab-case, matches the document id. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "document": {
      "description": "Complete definition document (version 1). See docs/playbooks.md for the schema: states with detect predicates, transitions with one allowlisted action (accessibilityAction, appAction launch/appInfo, selectPage, notificationManage dismiss/snooze, wait), postcondition, timeout, onFailure, optional rollbackAction and typed inputs.",
      "type": "object"
    },
    "id": {
      "description": "Definition id: lowercase kebab-case, matches the document id.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_playbooks_list

List playbook definitions on shared storage with title, package, states, action types, revision and whether the exact revision is owner-activated. Invalid files are reported as invalid rows, never executed. Needs playbooks.read or the explicit command.playbooksList grant. Works in safe mode.

Ordinary command: `playbooksList`. [Token scope definitions](token-permissions.md#playbookslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("playbooksList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "playbooksList"}))`. Lua: set `request.type = "playbooksList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_policy_confirm

Approve or deny a pending policy owner-confirmation. Phone UI only; approvals are single-use, bound to the exact actor and canonical arguments, and expire in 120 seconds.

Ordinary command: `policyConfirm`. [Token scope definitions](token-permissions.md#policyconfirm). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("policyConfirm", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "policyConfirm"}))`. Lua: set `request.type = "policyConfirm"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirmationId` | Yes | `string` | `Not declared` | Pending confirmation id. {"maxLength": 64} |
| `decision` | Yes | `string` | `Not declared` | approve or deny. {"enum": ["approve", "deny"]} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "decision": {
      "description": "approve or deny.",
      "type": "string",
      "enum": [
        "approve",
        "deny"
      ]
    },
    "confirmationId": {
      "description": "Pending confirmation id.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "confirmationId",
    "decision"
  ]
}
```

## dikciz_policy_get

Read the owner policy document (restrict-only rules), its revision, degraded state and pending confirmations. Owner only; policy state is private and excluded from backup, sync and undo.

Ordinary command: `policyGet`. [Token scope definitions](token-permissions.md#policyget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("policyGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "policyGet"}))`. Lua: set `request.type = "policyGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_policy_simulate

Dry-run/explain a policy decision for a command type or automation action, optionally as another actor kind with hypothetical context overrides or a hypothetical document. Overrides are labelled hypothetical and can never authorise a real call. Owner only.

Ordinary command: `policySimulate`. [Token scope definitions](token-permissions.md#policysimulate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("policySimulate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "policySimulate"}))`. Lua: set `request.type = "policySimulate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | No | `string` | `Not declared` | Automation action to simulate. {"maxLength": 80} |
| `actorId` | No | `string` | `Not declared` | Actor id to simulate as. {"maxLength": 128} |
| `actorKind` | No | `string` | `Not declared` | Actor kind to simulate as (closed enum); default caller. {"maxLength": 40} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `commandType` | No | `string` | `Not declared` | Command type to simulate. {"maxLength": 80} |
| `contextOverrides` | No | `object` | `Not declared` | Hypothetical context: minutesOfDay, dayOfWeek, screenOn, keyguardLocked, phoneInHand, foregroundPackage, activeProfileId, activeContextModeId, charging, batteryPercent, safeMode. |
| `document` | No | `object` | `Not declared` | Hypothetical policy document instead of the stored one. |
| `recordDryRun` | No | `boolean` | `Not declared` | Record this simulation as the bound dry run for a later dryRunFirst requirement (same actor/arguments). |
| `request` | No | `object` | `Not declared` | Request arguments for selector and binding checks. |
| `scriptGrants` | No | `array` | `Not declared` | Script grants for a simulated script actor. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "actorKind": {
      "description": "Actor kind to simulate as (closed enum); default caller.",
      "type": "string",
      "maxLength": 40
    },
    "request": {
      "description": "Request arguments for selector and binding checks.",
      "type": "object"
    },
    "commandType": {
      "description": "Command type to simulate.",
      "type": "string",
      "maxLength": 80
    },
    "actorId": {
      "description": "Actor id to simulate as.",
      "type": "string",
      "maxLength": 128
    },
    "scriptGrants": {
      "description": "Script grants for a simulated script actor.",
      "type": "array",
      "items": {
        "type": "string"
      }
    },
    "document": {
      "description": "Hypothetical policy document instead of the stored one.",
      "type": "object"
    },
    "recordDryRun": {
      "description": "Record this simulation as the bound dry run for a later dryRunFirst requirement (same actor/arguments).",
      "type": "boolean"
    },
    "action": {
      "description": "Automation action to simulate.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "contextOverrides": {
      "description": "Hypothetical context: minutesOfDay, dayOfWeek, screenOn, keyguardLocked, phoneInHand, foregroundPackage, activeProfileId, activeContextModeId, charging, batteryPercent, safeMode.",
      "type": "object"
    }
  },
  "required": []
}
```

## dikciz_policy_update

Replace the owner policy document under compare-and-swap: expectedRevision must match the current revision from dikciz_policy_get. Rules only ever restrict existing grants; they cannot grant or widen access. Owner only; emergencyDisabled is sensitive admin (owner token allowed).

Ordinary command: `policyUpdate`. [Token scope definitions](token-permissions.md#policyupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("policyUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "policyUpdate"}))`. Lua: set `request.type = "policyUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `document` | Yes | `object` | `Not declared` | {version:1, emergencyDisabled?, rules:[{id, effect:deny\|require\|allow, enabled?, commands?, families?, actions?, actors?{kinds,ids}, when?, require?, reason?}]}. Closed vocabularies; at most 64 rules. |
| `expectedRevision` | Yes | `string` | `Not declared` | Current policy revision (sha256:...) for CAS. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "document": {
      "description": "{version:1, emergencyDisabled?, rules:[{id, effect:deny|require|allow, enabled?, commands?, families?, actions?, actors?{kinds,ids}, when?, require?, reason?}]}. Closed vocabularies; at most 64 rules.",
      "type": "object"
    },
    "expectedRevision": {
      "description": "Current policy revision (sha256:...) for CAS.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "document",
    "expectedRevision"
  ]
}
```

## dikciz_policy_validate

Validate a candidate policy document without storing it: errors, warnings (including automation-action twins a command rule does not cover) and the revision it would have. Owner only.

Ordinary command: `policyValidate`. [Token scope definitions](token-permissions.md#policyvalidate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("policyValidate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "policyValidate"}))`. Lua: set `request.type = "policyValidate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `document` | Yes | `object` | `Not declared` | Candidate policy document. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "document": {
      "description": "Candidate policy document.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "document"
  ]
}
```

## dikciz_presence_get

Read screen/keyguard/user-present state and a heuristic phone-in-hand signal (inHand/onSurface/unknown with confidence and the signals used; never certainty). Sampling is on demand over a short sensor window, not continuous monitoring. Explicit command.presenceGet grant only; not widget-safe.

Ordinary command: `presenceGet`. [Token scope definitions](token-permissions.md#presenceget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("presenceGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "presenceGet"}))`. Lua: set `request.type = "presenceGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_privileged_app_state

Disable, enable, force-stop or clear data of an enrolled package through the allowlisted Shizuku facade (no generic shell). Explicit per-action selector grant only; there is no privileged write bundle. clearData and disabling a launcher/IME/telephony package need per-call phone confirmation; destructive caps apply. Critical packages and Frecency itself are refused. disable/enable are CAS-undoable; forceStop and clearData are not.

Ordinary command: `privilegedAppState`. [Token scope definitions](token-permissions.md#privilegedappstate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedAppState", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedAppState"}))`. Lua: set `request.type = "privilegedAppState"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["disable", "enable", "forceStop", "clearData"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "disable",
        "enable",
        "forceStop",
        "clearData"
      ]
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName",
    "action"
  ]
}
```

## dikciz_privileged_appops

Set one allowlisted app-op mode (runInBackground, runAnyInBackground, wakeLock, postNotification, pictureInPicture, startForeground) for an enrolled package through the Shizuku facade. Explicit per-op selector grant only. CAS-undoable.

Ordinary command: `privilegedAppops`. [Token scope definitions](token-permissions.md#privilegedappops). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedAppops", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedAppops"}))`. Lua: set `request.type = "privilegedAppops"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `mode` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 16} |
| `op` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["runInBackground", "runAnyInBackground", "wakeLock", "postNotification", "pictureInPicture", "startForeground"], "maxLength": 64} |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mode": {
      "type": "string",
      "maxLength": 16
    },
    "op": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "runInBackground",
        "runAnyInBackground",
        "wakeLock",
        "postNotification",
        "pictureInPicture",
        "startForeground"
      ]
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName",
    "op",
    "mode"
  ]
}
```

## dikciz_privileged_get

Read privileged bridge state: Shizuku/accessibility/notification gates and epochs, dormant-holder suspension, target enrolments, destructive caps and usage, pending phone confirmations, and the per-app notification policy with migration proposals. Owner-only and non-delegable: explicit command.privilegedGet grants are inert. Works in safe mode.

Ordinary command: `privilegedGet`. [Token scope definitions](token-permissions.md#privilegedget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedGet"}))`. Lua: set `request.type = "privilegedGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_privileged_permission

Grant or revoke one runtime permission the enrolled target declares, through the allowlisted Shizuku facade. Enrolment is dimensional (package x permission). Explicit per-action selector grant only. Grants need per-call phone confirmation and count against the daily cap. CAS-undoable.

Ordinary command: `privilegedPermission`. [Token scope definitions](token-permissions.md#privilegedpermission). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedPermission", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedPermission"}))`. Lua: set `request.type = "privilegedPermission"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["grant", "revoke"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `permission` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "grant",
        "revoke"
      ]
    },
    "permission": {
      "type": "string",
      "maxLength": 255
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName",
    "permission",
    "action"
  ]
}
```

## dikciz_privileged_role

Assign an enrolled package as holder of an allowlisted role (home, sms, browser, dialer, assistant) through the Shizuku facade, with holder read-back. Explicit per-role selector grant only. The home role needs per-call phone confirmation. CAS-undoable when a single previous holder can be restored.

Ordinary command: `privilegedRole`. [Token scope definitions](token-permissions.md#privilegedrole). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedRole", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedRole"}))`. Lua: set `request.type = "privilegedRole"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `role` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["home", "sms", "browser", "dialer", "assistant"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "role": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "home",
        "sms",
        "browser",
        "dialer",
        "assistant"
      ]
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "role",
    "packageName"
  ]
}
```

## dikciz_privileged_setting

Write one enumerated setting through the Shizuku facade: headsUpNotificationsEnabled and wifiScanAlwaysEnabled (boolean), windowAnimationScale/transitionAnimationScale/animatorDurationScale (discrete 0..5 steps), stayOnWhilePluggedIn (bitmask 0..7), immersiveModeConfirmations (confirmed|prompt). Explicit per-setting selector grant only. Enabled-accessibility-services, enabled-notification-listeners, package verifier and location mode are permanently excluded. CAS-undoable.

Ordinary command: `privilegedSetting`. [Token scope definitions](token-permissions.md#privilegedsetting). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedSetting", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedSetting"}))`. Lua: set `request.type = "privilegedSetting"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `settingId` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["headsUpNotificationsEnabled", "windowAnimationScale", "transitionAnimationScale", "animatorDurationScale", "stayOnWhilePluggedIn", "wifiScanAlwaysEnabled", "immersiveModeConfirmations"], "maxLength": 64} |
| `value` | Yes | `JSON value` | `Not declared` | Typed value for the settingId. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "value": {
      "description": "Typed value for the settingId."
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "settingId": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "headsUpNotificationsEnabled",
        "windowAnimationScale",
        "transitionAnimationScale",
        "animatorDurationScale",
        "stayOnWhilePluggedIn",
        "wifiScanAlwaysEnabled",
        "immersiveModeConfirmations"
      ]
    }
  },
  "required": [
    "settingId",
    "value"
  ]
}
```

## dikciz_privileged_state

Read enrolled-target state through the Shizuku facade: package enabled state, permission grant, app-op mode, role holders or an allowlisted setting value. Reads are enrolment-gated per target (setting reads need no enrolment). Needs privileged.read or an explicit command.privilegedState selector grant, and the bridge owner-enabled on the phone. Works in safe mode.

Ordinary command: `privilegedState`. [Token scope definitions](token-permissions.md#privilegedstate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedState", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedState"}))`. Lua: set `request.type = "privilegedState"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `kind` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["package", "permission", "appops", "role", "setting"], "maxLength": 64} |
| `op` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `packageName` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `permission` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `role` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `settingId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "op": {
      "type": "string",
      "maxLength": 64
    },
    "role": {
      "type": "string",
      "maxLength": 64
    },
    "kind": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "package",
        "permission",
        "appops",
        "role",
        "setting"
      ]
    },
    "permission": {
      "type": "string",
      "maxLength": 255
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "settingId": {
      "type": "string",
      "maxLength": 64
    }
  },
  "required": [
    "kind"
  ]
}
```

## dikciz_privileged_update

Update privileged bridge state. Owner-only. Gate enablement, target enrolment, root-server opt-in, confirmation approval, dormant-holder reaffirmation and reset are phone-only enrolment acts refused for owner tokens and jobs; caps and notification policy are sensitive admin (owner token allowed). patch fields: reset, shizuku{enabled}, rootServerAllowed, enrolments[{packageName,operationClass,subTarget}], caps{clearDataPerDay,disablePerDay,permissionGrantPerDay,writesPerHour}, accessibility{enabled}, notification{enabled}, notificationPolicy{defaultMode,apps,replyAllowedApps,actionAllowedApps,mediaAllowedApps,importantWidgetAddresses}, reaffirmHolders (feature:holder ids), confirmations{approve,deny}. Optional expectedRevision CAS from privilegedGet. Enabling a gate bumps its dormant-grant epoch: pre-existing scoped/script holders are suspended until reaffirmed on the phone.

Ordinary command: `privilegedUpdate`. [Token scope definitions](token-permissions.md#privilegedupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("privilegedUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "privilegedUpdate"}))`. Lua: set `request.type = "privilegedUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `fieldClass` | No | `string` | `Not declared` | Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only. {"maxLength": 16} |
| `patch` | Yes | `object` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "type": "object"
    },
    "expectedRevision": {
      "type": "string",
      "maxLength": 80
    },
    "fieldClass": {
      "description": "Optional claim: admin or enrolment. Derived server-side from patch keys; a mismatched claim is denied. Absent is accepted for admin patches only.",
      "type": "string",
      "maxLength": 16
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_profile_switch

Switch the active profile in one journaled config revision: active profile, its selected/home page and its theme apply together. dryRun returns the diff and writes nothing. Optional expectedConfigRevision CAS. Emits profileChanged. Blocked in safe mode unless dryRun. Needs explicit command.profileSwitch or launcher.edit.v5.

Ordinary command: `profileSwitch`. [Token scope definitions](token-permissions.md#profileswitch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("profileSwitch", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "profileSwitch"}))`. Lua: set `request.type = "profileSwitch"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `dryRun` | No | `boolean` | `Not declared` | Preview only: return diff, write nothing. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `profileId` | Yes | `string` | `Not declared` | Profile id to activate. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "dryRun": {
      "description": "Preview only: return diff, write nothing.",
      "type": "boolean"
    },
    "profileId": {
      "description": "Profile id to activate.",
      "type": "string",
      "maxLength": 80
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "profileId"
  ]
}
```

## dikciz_profiles_list

List layout profiles (named views over the shared page set): id, title, pageIds, homePageId, selectedPageId, optional themeId/dock/gesture overrides, active profile, unassigned pages, and whether profiles are materialized (absent namespace means one implicit all-pages default profile). Pages outside the active profile are hidden from paging but remain editable; explicit selectPage to a hidden page still renders it. Needs explicit command.profilesList, launcher.read.v4 or launcher.edit.v5.

Ordinary command: `profilesList`. [Token scope definitions](token-permissions.md#profileslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("profilesList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "profilesList"}))`. Lua: set `request.type = "profilesList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_profiles_update

Validated partial update: patch {upsert?[profile], delete?[profileId], activeProfileId?, saveCurrentAs?{id,title}}. First update materializes the implicit default profile. Deleting the active profile requires setting another active profile in the same patch; deleting every profile is rejected. Profile pageIds must exist; unassigned pages stay listed, never silently dropped. An upsert removing the selected/home page repairs the top-level selection into the active profile. Introducing a toggleDnd gesture override additionally needs the owner or explicit command.dndSet. Optional expectedConfigRevision CAS. Journaled for undo. Blocked in safe mode. Needs explicit command.profilesUpdate or launcher.edit.v5.

Ordinary command: `profilesUpdate`. [Token scope definitions](token-permissions.md#profilesupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("profilesUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "profilesUpdate"}))`. Lua: set `request.type = "profilesUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `patch` | Yes | `object` | `Not declared` | Patch object: upsert, delete, activeProfileId, saveCurrentAs. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "description": "Patch object: upsert, delete, activeProfileId, saveCurrentAs.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_provider_catalogue

List installed Android app-widget providers with provider component, package, label, description, minimum and target-cell sizes, and configurable/reconfigurable flags. Optional query filters on label and package; offset/limit page the result (follow nextOffset while hasMore).

Ordinary command: `providerCatalogue`. [Token scope definitions](token-permissions.md#providercatalogue). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("providerCatalogue", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "providerCatalogue"}))`. Lua: set `request.type = "providerCatalogue"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"minimum": 1, "maximum": 512} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"minimum": 0, "maximum": 100000} |
| `query` | No | `string` | `Not declared` | Case-insensitive filter matched against the app label and its package name. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "query": {
      "description": "Case-insensitive filter matched against the app label and its package name.",
      "type": "string",
      "maxLength": 256
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_provider_manage

action add: provider component from dikciz_provider_catalogue, optional pageId (default selected) and title. Binding or provider configuration may need the phone owner's approval, so the result state is added, bind_approval_pending or configuration_pending; verify with dikciz_home_get before claiming the widget exists. Only one provider add may be pending. action reconfigure: widgetAddress of a provider widget with a configuration activity; opens it on the phone and reports configuration_pending. Locked pages/widgets refuse. The echoed provider component (and default title on add) is null for a hidden provider without hidden authority. Blocked in safe mode.

Ordinary command: `providerManage`. [Token scope definitions](token-permissions.md#providermanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("providerManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "providerManage"}))`. Lua: set `request.type = "providerManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | One of add or reconfigure. {"enum": ["add", "reconfigure"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `pageId` | No | `string` | `Not declared` | Stable Frecency page ID from dikciz_snapshot. {"maxLength": 256} |
| `provider` | No | `string` | `Not declared` | Provider component from dikciz_provider_catalogue, such as com.example/com.example.WidgetProvider. {"maxLength": 512} |
| `title` | No | `string` | `Not declared` | Optional appGroup label. Omit it to use the default label. {"maxLength": 8192} |
| `widgetAddress` | No | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "provider": {
      "description": "Provider component from dikciz_provider_catalogue, such as com.example/com.example.WidgetProvider.",
      "type": "string",
      "maxLength": 512
    },
    "action": {
      "description": "One of add or reconfigure.",
      "type": "string",
      "maxLength": 32,
      "enum": [
        "add",
        "reconfigure"
      ]
    },
    "pageId": {
      "description": "Stable Frecency page ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "title": {
      "description": "Optional appGroup label. Omit it to use the default label.",
      "type": "string",
      "maxLength": 8192
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_remote_access_info

Read the verified caller identity, effective grants, expiresAt, requestsPerMinute and exact smsAddresses restrictions. Restricted SMS reads require filter.address. Local owner bindings need no bearer token. Does not return credentials or verifiers.

Ordinary command: `remoteAccessInfo`. [Token scope definitions](token-permissions.md#remoteaccessinfo). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("remoteAccessInfo", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "remoteAccessInfo"}))`. Lua: set `request.type = "remoteAccessInfo"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_remote_auth_disable

Allow headerless local-tunnel control while retaining the existing phone-configured verifier.

Ordinary command: `remoteAuthDisable`. [Token scope definitions](token-permissions.md#remoteauthdisable). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("remoteAuthDisable", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "remoteAuthDisable"}))`. Lua: set `request.type = "remoteAuthDisable"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_remote_auth_enable

Require the existing phone-configured remote bearer credential on both remote control planes.

Ordinary command: `remoteAuthEnable`. [Token scope definitions](token-permissions.md#remoteauthenable). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("remoteAuthEnable", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "remoteAuthEnable"}))`. Lua: set `request.type = "remoteAuthEnable"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_remote_auth_status

Read remote WebSocket and MCP bearer-auth state without exposing its verifier.

Ordinary command: `remoteAuthStatus`. [Token scope definitions](token-permissions.md#remoteauthstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("remoteAuthStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "remoteAuthStatus"}))`. Lua: set `request.type = "remoteAuthStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_remote_tokens

Remote access-token administration. Explicit command/action grants can delegate these operations. Creating/updating/rotating credentials can confer full owner authority. catalog lists finite permission grants. list returns metadata; create requires name and permissions and returns its generated token once. update requires id and optional name/permissions/enabled/expiry/rate/SMS-address rules; rotate requires id and returns a replacement token once, invalidating the previous secret immediately; revoke requires id. Optional expiresAt is epoch milliseconds (0 means none), requestsPerMinute is 0..10000 (0 means unlimited), and smsAddresses is an exact address allowlist. Restricted SMS reads require filter.address. Authentication must be enabled before creating tokens. Existing tokens, including disabled tokens, prevent disabling or clearing authentication. Local owner bindings, full-owner credentials and explicit remoteTokens operation grants can administer tokens.

Ordinary command: `remoteTokens`. [Token scope definitions](token-permissions.md#remotetokens). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("remoteTokens", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "remoteTokens"}))`. Lua: set `request.type = "remoteTokens"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["catalog", "list", "create", "update", "revoke", "rotate"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `enabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `expiresAt` | No | `integer` | `Not declared` | Expiry in epoch milliseconds. Zero means no expiry. {"minimum": 0, "maximum": 9223372036854775807} |
| `id` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 16, "pattern": "^[a-f0-9]{16}$"} |
| `name` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |
| `permissions` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 4096} |
| `requestsPerMinute` | No | `integer` | `Not declared` | Accepted commands per rolling minute across all entrypoints. Zero means unlimited. {"minimum": 0, "maximum": 10000} |
| `smsAddresses` | No | `array` | `Not declared` | Optional exact SMS addresses. Restricted reads require filter.address; sending requires an exact recipient. Empty permits all addresses. {"maxItems": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "smsAddresses": {
      "maxItems": 64,
      "uniqueItems": true,
      "description": "Optional exact SMS addresses. Restricted reads require filter.address; sending requires an exact recipient. Empty permits all addresses.",
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 64
      }
    },
    "permissions": {
      "minItems": 1,
      "maxItems": 4096,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "description": "Exact known grant ID from remoteTokens catalog.",
        "type": "string",
        "maxLength": 256
      }
    },
    "name": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "action": {
      "type": "string",
      "maxLength": 16,
      "enum": [
        "catalog",
        "list",
        "create",
        "update",
        "revoke",
        "rotate"
      ]
    },
    "id": {
      "pattern": "^[a-f0-9]{16}$",
      "type": "string",
      "maxLength": 16
    },
    "requestsPerMinute": {
      "maximum": 10000,
      "description": "Accepted commands per rolling minute across all entrypoints. Zero means unlimited.",
      "type": "integer",
      "minimum": 0
    },
    "enabled": {
      "type": "boolean"
    },
    "expiresAt": {
      "maximum": 9223372036854775807,
      "description": "Expiry in epoch milliseconds. Zero means no expiry.",
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_request_device_access

Ask the phone owner to grant one deviceAccess requirement from automationStatus. Posts a targeted notification and consent prompt. Never grants automatically or retries the blocked operation. Read state and notificationPosted before telling the user to check the phone.

Ordinary command: `requestDeviceAccess`. [Token scope definitions](token-permissions.md#requestdeviceaccess). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("requestDeviceAccess", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "requestDeviceAccess"}))`. Lua: set `request.type = "requestDeviceAccess"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `requirementId` | Yes | `string` | `Not declared` | Exact requirement ID from automationStatus.deviceAccess.requirements. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "requirementId": {
      "description": "Exact requirement ID from automationStatus.deviceAccess.requirements.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "requirementId"
  ]
}
```

## dikciz_resource_control

Stop one resource: target script/widget disables future configuration work; imageStream/speechStream stops capture. Supply target and id, plus pageId for widgets. Legacy scriptId is accepted alone. target activation is the explicit owner-only activation action: units lists exact inactive unit keys (script:<id>, widget:<id>, customApp:<id> from automationStatus.inactiveUnitDetails) to pin; scoped tokens and placed content can never activate, and saving configuration never pins. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `resourceControl`. [Token scope definitions](token-permissions.md#resourcecontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("resourceControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "resourceControl"}))`. Lua: set `request.type = "resourceControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 160} |
| `pageId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `scriptId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `target` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["script", "widget", "imageStream", "speechStream", "activation"]} |
| `units` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 512} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "scriptId": {
      "type": "string",
      "maxLength": 80
    },
    "id": {
      "type": "string",
      "maxLength": 160
    },
    "units": {
      "minItems": 1,
      "maxItems": 512,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 160
      }
    },
    "pageId": {
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "target": {
      "type": "string",
      "enum": [
        "script",
        "widget",
        "imageStream",
        "speechStream",
        "activation"
      ]
    }
  },
  "required": []
}
```

## dikciz_resource_usage

Read measured process CPU/RAM/storage, UID network counters and command executor CPU grouped by actor. Explicitly excludes unmeasurable per-widget battery and WebView CPU attribution. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `resourceUsage`. [Token scope definitions](token-permissions.md#resourceusage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("resourceUsage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "resourceUsage"}))`. Lua: set `request.type = "resourceUsage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_restart

Acknowledge, then recreate the launcher and listeners without killing the process or changing saved configuration. Reconnect and verify a new instanceId through dikciz_device_info. safeMode true restarts into safe mode (bundled home page only, mutations blocked except recovery) and needs the explicit launcher.safeMode grant; a plain restart, including leaving safe mode with safeMode false, needs the explicit command.restart grant. Neither is part of launcher.edit.

Ordinary command: `restart`. [Token scope definitions](token-permissions.md#restart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("restart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "restart"}))`. Lua: set `request.type = "restart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `safeMode` | No | `boolean` | `Not declared` | Restart into safe mode. Defaults to false. Entering safe mode needs the launcher.safeMode grant; leaving it needs command.restart. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "safeMode": {
      "description": "Restart into safe mode. Defaults to false. Entering safe mode needs the launcher.safeMode grant; leaving it needs command.restart.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_role_request

Request the HOME role through the system dialog (owner confirms on the phone; result is requested, then verified by re-reading the holder). Only HOME is requestable by Frecency; assistant/sms/browser/dialer require component sets Frecency does not declare and must not declare merely to request roles, so those open the default-apps Settings screen and report settings_opened. Explicit command.roleRequest grant only.

Ordinary command: `roleRequest`. [Token scope definitions](token-permissions.md#rolerequest). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("roleRequest", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "roleRequest"}))`. Lua: set `request.type = "roleRequest"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `role` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["home", "sms", "browser", "dialer", "assistant"], "maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "role": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "home",
        "sms",
        "browser",
        "dialer",
        "assistant"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "role"
  ]
}
```

## dikciz_roles_list

RoleManager roles relevant to a launcher (home, sms, browser, dialer, assistant) with current holder package, whether Frecency holds/is eligible, and honest unknown where Android restricts holder reads. Explicit command.rolesList grant or apps.read.v4.

Ordinary command: `rolesList`. [Token scope definitions](token-permissions.md#roleslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("rolesList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "rolesList"}))`. Lua: set `request.type = "rolesList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_screenshot

Capture a bounded PNG of the launcher.

Ordinary command: `screenshot`. [Token scope definitions](token-permissions.md#screenshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("screenshot", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "screenshot"}))`. Lua: set `request.type = "screenshot"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_script_authority

Manage automation policy and subscription authority: policyUpsert, policyDelete, subscriptionUpsert, subscriptionDelete. Owner-only and non-delegable: explicit grants are inert for scoped tokens. policy: {id,title,enabled,capabilities,actions,mediaSessionPackages,notificationActionPackages}. subscription: {scriptId,policyId,enabled,subscriptions:[{event,minimumIntervalMilliseconds,...}]}. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `scriptAuthorityManage`. [Token scope definitions](token-permissions.md#scriptauthoritymanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("scriptAuthorityManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "scriptAuthorityManage"}))`. Lua: set `request.type = "scriptAuthorityManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["policyUpsert", "policyDelete", "subscriptionUpsert", "subscriptionDelete"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `policy` | No | `object` | `Not declared` | Automation policy document. |
| `subscription` | No | `object` | `Not declared` | Automation script subscription document. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "policyUpsert",
        "policyDelete",
        "subscriptionUpsert",
        "subscriptionDelete"
      ]
    },
    "id": {
      "type": "string",
      "maxLength": 128
    },
    "subscription": {
      "description": "Automation script subscription document.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "type": "string",
      "maxLength": 128
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "policy": {
      "description": "Automation policy document.",
      "type": "object"
    }
  },
  "required": [
    "action",
    "id"
  ]
}
```

## dikciz_script_logs

Read the bounded, sanitized script-log snapshot.

Ordinary command: `scriptLogs`. [Token scope definitions](token-permissions.md#scriptlogs). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("scriptLogs", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "scriptLogs"}))`. Lua: set `request.type = "scriptLogs"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_script_manage

Manage script records: create, update, delete, enable, setSource. Sensitive explicit command.scriptManage grant only; no bundle. Source is syntax-checked before save. Automation policy/subscription authority is separate and owner-only (dikciz_script_authority). record: {title, enabled, language lua|javascript, apiVersion}. Optional expectedConfigRevision CAS; undo-journalled.

Ordinary command: `scriptManage`. [Token scope definitions](token-permissions.md#scriptmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("scriptManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "scriptManage"}))`. Lua: set `request.type = "scriptManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["create", "update", "delete", "enable", "setSource"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `enabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `expectedConfigRevision` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `record` | No | `object` | `Not declared` | Script record fields. |
| `source` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "record": {
      "description": "Script record fields.",
      "type": "object"
    },
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "create",
        "update",
        "delete",
        "enable",
        "setSource"
      ]
    },
    "id": {
      "type": "string",
      "maxLength": 128
    },
    "source": {
      "type": "string",
      "maxLength": 1000000
    },
    "expectedConfigRevision": {
      "type": "string",
      "maxLength": 128
    },
    "enabled": {
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "id"
  ]
}
```

## dikciz_scroll_by

Scroll the selected page by an exact pixel delta.

Ordinary command: `scrollBy`. [Token scope definitions](token-permissions.md#scrollby). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("scrollBy", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "scrollBy"}))`. Lua: set `request.type = "scrollBy"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `deltaY` | Yes | `integer` | `Not declared` | Vertical pixel delta. Positive moves down. {"minimum": -10000, "maximum": 10000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "deltaY": {
      "description": "Vertical pixel delta. Positive moves down.",
      "maximum": 10000,
      "type": "integer",
      "minimum": -10000
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "deltaY"
  ]
}
```

## dikciz_scroll_to

Scroll the selected page to a semantic ID.

Ordinary command: `scrollTo`. [Token scope definitions](token-permissions.md#scrollto). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("scrollTo", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "scrollTo"}))`. Lua: set `request.type = "scrollTo"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from dikciz_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "semanticId": {
      "description": "Stable Frecency semantic ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "semanticId"
  ]
}
```

## dikciz_search_collections

List local search collections and document counts. docs and tools are protected, rebuilt from the installed APK. Other collections contain only explicitly indexed owner content.

Ordinary command: `searchCollections`. [Token scope definitions](token-permissions.md#searchcollections). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchCollections", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchCollections"}))`. Lua: set `request.type = "searchCollections"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `5` | See the complete schema below. {"minimum": 1, "maximum": 20} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 10000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 10000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 5,
      "maximum": 20,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_search_index

Atomically upsert, remove or clear owner search documents. Reserved docs/tools collections cannot be changed. Upsert replaces IDs and accepts at most 32 documents with id, title, text and optional aliases/uri. Remove requires ids; clear removes one collection. Search indexes do not crawl files or private data. Maximum 2000 documents per custom collection, 10000 overall. Mutations are unavailable in read-only mode.

Ordinary command: `searchIndex`. [Token scope definitions](token-permissions.md#searchindex). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchIndex", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchIndex"}))`. Lua: set `request.type = "searchIndex"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["upsert", "remove", "clear"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `collection` | Yes | `string` | `Not declared` | Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text. {"maxLength": 64, "pattern": "^[a-z][a-z0-9_.-]{0,63}$"} |
| `documents` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 32} |
| `ids` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 32} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "documents": {
      "minItems": 1,
      "maxItems": 32,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "aliases": {
            "description": "Optional synonyms and alternative task descriptions.",
            "type": "string",
            "maxLength": 8192
          },
          "id": {
            "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$",
            "description": "Exact opaque document ID. It is a database key, never a file path.",
            "type": "string",
            "maxLength": 256
          },
          "text": {
            "minLength": 1,
            "description": "Nonempty searchable document text.",
            "type": "string",
            "maxLength": 32768
          },
          "title": {
            "minLength": 1,
            "description": "Human-readable document title.",
            "type": "string",
            "maxLength": 512
          },
          "uri": {
            "description": "Optional source reference, never fetched automatically.",
            "type": "string",
            "maxLength": 1024
          }
        },
        "required": [
          "id",
          "title",
          "text"
        ]
      }
    },
    "action": {
      "type": "string",
      "maxLength": 16,
      "enum": [
        "upsert",
        "remove",
        "clear"
      ]
    },
    "ids": {
      "minItems": 1,
      "maxItems": 32,
      "type": "array",
      "items": {
        "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$",
        "description": "Exact opaque document ID. It is a database key, never a file path.",
        "type": "string",
        "maxLength": 256
      }
    },
    "collection": {
      "pattern": "^[a-z][a-z0-9_.-]{0,63}$",
      "description": "Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text.",
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "collection",
    "action"
  ]
}
```

## dikciz_search_provider_execute

Execute one result by providerId and actionId from dikciz_search_providers_query; pass the same query for the web provider. Revalidated at fire time (provider still enabled, custom action still defined, app still installed and not hidden). File results are informational and return unsupported. Outcomes are honest: launched, requested, unsupported, unavailable or permission_required, never a claimed success that did not happen. Explicit command.searchProviderExecute grant only.

Ordinary command: `searchProviderExecute`. [Token scope definitions](token-permissions.md#searchproviderexecute). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchProviderExecute", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchProviderExecute"}))`. Lua: set `request.type = "searchProviderExecute"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `actionId` | Yes | `string` | `Not declared` | Action id from the query result. {"maxLength": 512} |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `providerId` | Yes | `string` | `Not declared` | Provider id from the query result. {"maxLength": 80} |
| `query` | No | `string` | `Not declared` | Original query; required for the web provider. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "providerId": {
      "description": "Provider id from the query result.",
      "type": "string",
      "maxLength": 80
    },
    "query": {
      "description": "Original query; required for the web provider.",
      "type": "string",
      "maxLength": 128
    },
    "actionId": {
      "description": "Action id from the query result.",
      "type": "string",
      "maxLength": 512
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "providerId",
    "actionId"
  ]
}
```

## dikciz_search_providers_get

Read the ordered search provider registry (apps, contacts, files, web, settings, actions) with enabled state, privacy class (localOnly, localOnlySensitive, queryLeavesDeviceOnExecute), availability and reason, plus custom action titles/aliases. File roots and the web template are private state: bundle holders see counts/redaction only; owner and explicit command.searchProvidersGet holders see values. Custom action intent payloads are never returned. Contacts/files are disabled by default; contacts is unavailable in the hardened build (no contacts permission declared). Needs explicit command.searchProvidersGet, launcher.read.v4 or launcher.edit.v5.

Ordinary command: `searchProvidersGet`. [Token scope definitions](token-permissions.md#searchprovidersget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchProvidersGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchProvidersGet"}))`. Lua: set `request.type = "searchProvidersGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_search_providers_query

Run one query across enabled providers and return ranked results (exact title, prefix, alias, substring, subtitle, web last; frecency score and provider order break ties within a tier). Results carry providerId, providerKind, actionId, title, subtitle, tier and score only; custom intent payloads are never returned and custom-action subtitles name the destination scheme class only (the owner drawer names the exact destination, so a spoofed title cannot present as an app or Settings result). Contacts/files providers are skipped with grant_required unless the caller also holds contacts/files authority. The web provider matches locally; the query leaves the device only on execute. Explicit command.searchProvidersQuery grant only; no bundle includes it.

Ordinary command: `searchProvidersQuery`. [Token scope definitions](token-permissions.md#searchprovidersquery). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchProvidersQuery", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchProvidersQuery"}))`. Lua: set `request.type = "searchProvidersQuery"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `limit` | No | `integer` | `Not declared` | Maximum results, 1 to 100. Defaults to 30. {"minimum": 1, "maximum": 100} |
| `query` | Yes | `string` | `Not declared` | Search query, at most 128 characters. {"maxLength": 128} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "query": {
      "description": "Search query, at most 128 characters.",
      "type": "string",
      "maxLength": 128
    },
    "limit": {
      "description": "Maximum results, 1 to 100. Defaults to 30.",
      "maximum": 100,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "query"
  ]
}
```

## dikciz_search_providers_update

Validated partial update: patch {providers?[{id,kind,enabled,title}], customActions?[{id,title,aliases,intentAction,data}] or null, fileRoots?[absolute paths], webSearchUrlTemplate? (https URL containing {query}, plain host, no userinfo)}. Custom actions, file roots and the web template are private security-policy state, never written to the public config document; writing them needs the owner or explicit command.searchProvidersUpdate plus command.searchProviderExecute (launcher.edit.v5 edits provider enable/order only). Custom actions are a closed allowlist: VIEW with https/http/geo/market data, DIAL with tel data, SENDTO with mailto/sms/smsto data; data is required and shape-checked, no component or extras, no direct-call/settings/share actions. File roots are canonicalized and app-private/system roots are rejected. Optional expectedConfigRevision CAS. Journaled for undo (config part). Blocked in safe mode. Needs explicit command.searchProvidersUpdate or launcher.edit.v5.

Ordinary command: `searchProvidersUpdate`. [Token scope definitions](token-permissions.md#searchprovidersupdate). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchProvidersUpdate", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchProvidersUpdate"}))`. Lua: set `request.type = "searchProvidersUpdate"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `expectedConfigRevision` | No | `string` | `Not declared` | Optional sha256: config revision CAS. {"maxLength": 80} |
| `patch` | Yes | `object` | `Not declared` | Patch object: providers, customActions, fileRoots, webSearchUrlTemplate. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "patch": {
      "description": "Patch object: providers, customActions, fileRoots, webSearchUrlTemplate.",
      "type": "object"
    },
    "expectedConfigRevision": {
      "description": "Optional sha256: config revision CAS.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "patch"
  ]
}
```

## dikciz_search_query

Search offline collections with weighted BM25, exact identifier boosts, prefixes, authored aliases and bounded typo correction. No model or network. collection defaults to docs; tools returns current input schemas permitted by trusted turn access; files searches the metadata-only file index (files.read.v2, name/path/size/mtime, never contents). Results include excerpts and IDs for searchRead. Plain text only, no SQL or FTS operators. Follow total/hasMore with limit and offset.

Ordinary command: `searchQuery`. [Token scope definitions](token-permissions.md#searchquery). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchQuery", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchQuery"}))`. Lua: set `request.type = "searchQuery"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `collection` | No | `string` | `"docs"` | Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text. {"maxLength": 64, "pattern": "^[a-z][a-z0-9_.-]{0,63}$"} |
| `fuzzy` | No | `boolean` | `true` | See the complete schema below. |
| `limit` | No | `integer` | `5` | See the complete schema below. {"minimum": 1, "maximum": 20} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 10000} |
| `query` | Yes | `string` | `Not declared` | Plain text task, identifier or keywords, up to 16 normalized terms. {"minLength": 1, "maxLength": 512} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 10000,
      "type": "integer",
      "minimum": 0
    },
    "query": {
      "minLength": 1,
      "description": "Plain text task, identifier or keywords, up to 16 normalized terms.",
      "type": "string",
      "maxLength": 512
    },
    "limit": {
      "default": 5,
      "maximum": 20,
      "type": "integer",
      "minimum": 1
    },
    "collection": {
      "default": "docs",
      "pattern": "^[a-z][a-z0-9_.-]{0,63}$",
      "description": "Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text.",
      "type": "string",
      "maxLength": 64
    },
    "fuzzy": {
      "default": true,
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "query"
  ]
}
```

## dikciz_search_read

Read the full text of one exact search result ID in a collection. docs is the default. tools returns a live contract only when permitted by trusted turn access. Never reads paths or external URLs.

Ordinary command: `searchRead`. [Token scope definitions](token-permissions.md#searchread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("searchRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "searchRead"}))`. Lua: set `request.type = "searchRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `collection` | No | `string` | `"docs"` | Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text. {"maxLength": 64, "pattern": "^[a-z][a-z0-9_.-]{0,63}$"} |
| `id` | Yes | `string` | `Not declared` | Exact opaque document ID. It is a database key, never a file path. {"maxLength": 256, "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$"} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "collection": {
      "default": "docs",
      "pattern": "^[a-z][a-z0-9_.-]{0,63}$",
      "description": "Lowercase collection name. docs and tools are protected built-ins; other names scope explicitly indexed owner text.",
      "type": "string",
      "maxLength": 64
    },
    "id": {
      "pattern": "^[A-Za-z0-9][A-Za-z0-9_.:/#-]{0,255}$",
      "description": "Exact opaque document ID. It is a database key, never a file path.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_select_page

Select one page by its stable ID.

Ordinary command: `selectPage`. [Token scope definitions](token-permissions.md#selectpage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("selectPage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "selectPage"}))`. Lua: set `request.type = "selectPage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `pageId` | Yes | `string` | `Not declared` | Stable Frecency page ID from dikciz_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "pageId": {
      "description": "Stable Frecency page ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "pageId"
  ]
}
```

## dikciz_sensor_readings

Read a bounded sample window for all hardware sensors, including multiple sensors of one type. sensorId comes from this inventory. Follow hasMore. Each sensor reports actual values, accuracy, timestamp or an explicit unavailable reason. Registrations stop when the request ends.

Ordinary command: `sensorReadings`. [Token scope definitions](token-permissions.md#sensorreadings). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sensorReadings", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sensorReadings"}))`. Lua: set `request.type = "sensorReadings"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `sensorId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `timeoutMilliseconds` | No | `integer` | `1000` | See the complete schema below. {"minimum": 1, "maximum": 5000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "timeoutMilliseconds": {
      "default": 1000,
      "maximum": 5000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "sensorId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    }
  },
  "required": []
}
```

## dikciz_sensor_stream_read

Read raw ordered samples after a sequence cursor. Pass nextSequence to continue. lostSamples reports samples evicted before this read. Reads leave other cursors unchanged.

Ordinary command: `sensorStreamRead`. [Token scope definitions](token-permissions.md#sensorstreamread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sensorStreamRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sensorStreamRead"}))`. Lua: set `request.type = "sensorStreamRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `afterSequence` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `64` | See the complete schema below. {"minimum": 1, "maximum": 128} |
| `sessionId` | Yes | `string` | `Not declared` | ID returned by sensorStreamStart. The session belongs to the caller. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "afterSequence": {
      "default": 0,
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 64,
      "maximum": 128,
      "type": "integer",
      "minimum": 1
    },
    "sessionId": {
      "description": "ID returned by sensorStreamStart. The session belongs to the caller.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "sessionId"
  ]
}
```

## dikciz_sensor_stream_start

Start a caller-owned raw Android sensor session. Discover sensorId with sensorReadings. Sampling period is a request. Background capture explicitly starts a foreground service.

Ordinary command: `sensorStreamStart`. [Token scope definitions](token-permissions.md#sensorstreamstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sensorStreamStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sensorStreamStart"}))`. Lua: set `request.type = "sensorStreamStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `background` | No | `boolean` | `false` | See the complete schema below. |
| `batchLatencyMilliseconds` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 10000} |
| `capacity` | No | `integer` | `400` | See the complete schema below. {"minimum": 1, "maximum": 4096} |
| `deliveryIntervalMilliseconds` | No | `integer` | `Not declared` | Optional live batches for the calling custom app or the owning token's WebSocket connections. Remote delivery also requires sensorStreamRead. {"minimum": 50, "maximum": 5000} |
| `durationMilliseconds` | No | `integer` | `60000` | See the complete schema below. {"minimum": 1000, "maximum": 7200000} |
| `historyMilliseconds` | No | `integer` | `2000` | See the complete schema below. {"minimum": 1, "maximum": 60000} |
| `samplingPeriodMicroseconds` | No | `integer` | `20000` | See the complete schema below. {"minimum": 0, "maximum": 10000000} |
| `sensorId` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "durationMilliseconds": {
      "default": 60000,
      "maximum": 7200000,
      "type": "integer",
      "minimum": 1000
    },
    "background": {
      "default": false,
      "type": "boolean"
    },
    "batchLatencyMilliseconds": {
      "default": 0,
      "maximum": 10000,
      "type": "integer",
      "minimum": 0
    },
    "deliveryIntervalMilliseconds": {
      "maximum": 5000,
      "description": "Optional live batches for the calling custom app or the owning token's WebSocket connections. Remote delivery also requires sensorStreamRead.",
      "type": "integer",
      "minimum": 50
    },
    "historyMilliseconds": {
      "default": 2000,
      "maximum": 60000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "sensorId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "samplingPeriodMicroseconds": {
      "default": 20000,
      "maximum": 10000000,
      "type": "integer",
      "minimum": 0
    },
    "capacity": {
      "default": 400,
      "maximum": 4096,
      "type": "integer",
      "minimum": 1
    }
  },
  "required": [
    "sensorId"
  ]
}
```

## dikciz_sensor_stream_status

Read a sensor session's observed rate, newest sample age, retained and evicted counts, deadline and terminal reason.

Ordinary command: `sensorStreamStatus`. [Token scope definitions](token-permissions.md#sensorstreamstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sensorStreamStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sensorStreamStatus"}))`. Lua: set `request.type = "sensorStreamStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `sessionId` | Yes | `string` | `Not declared` | ID returned by sensorStreamStart. The session belongs to the caller. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "sessionId": {
      "description": "ID returned by sensorStreamStart. The session belongs to the caller.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "sessionId"
  ]
}
```

## dikciz_sensor_stream_stop

Release the Android listener and any wake lease for a caller-owned sensor session.

Ordinary command: `sensorStreamStop`. [Token scope definitions](token-permissions.md#sensorstreamstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sensorStreamStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sensorStreamStop"}))`. Lua: set `request.type = "sensorStreamStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `sessionId` | Yes | `string` | `Not declared` | ID returned by sensorStreamStart. The session belongs to the caller. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "sessionId": {
      "description": "ID returned by sensorStreamStart. The session belongs to the caller.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "sessionId"
  ]
}
```

## dikciz_sensor_trigger_status

Read sensor-trigger definitions with per-trigger availability (sensor present, permission-free, armed by a subscriber) and last coarsened state. Light, proximity and motion are permission-free; step needs ACTIVITY_RECOGNITION, which this build does not declare, so step triggers never arm. Needs sensors.read.v2 or the explicit command.sensorTriggerStatus grant. Works in safe mode.

Ordinary command: `sensorTriggerStatus`. [Token scope definitions](token-permissions.md#sensortriggerstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sensorTriggerStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sensorTriggerStatus"}))`. Lua: set `request.type = "sensorTriggerStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_set_text

Set an editable text input or text widget by semantic ID.

Ordinary command: `setText`. [Token scope definitions](token-permissions.md#settext). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("setText", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "setText"}))`. Lua: set `request.type = "setText"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from dikciz_snapshot. {"maxLength": 256} |
| `text` | Yes | `string` | `Not declared` | New editable input or text widget value. {"maxLength": 8192} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "semanticId": {
      "description": "Stable Frecency semantic ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "text": {
      "description": "New editable input or text widget value.",
      "type": "string",
      "maxLength": 8192
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "semanticId",
    "text"
  ]
}
```

## dikciz_share_inbox_list

List pending received shares (owner-only): metadata, text digest and, for the owner, bounded text. Streams stay in private storage until forwarded or discarded; expiry is 24 h.

Ordinary command: `shareInboxList`. [Token scope definitions](token-permissions.md#shareinboxlist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shareInboxList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shareInboxList"}))`. Lua: set `request.type = "shareInboxList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_share_inbox_manage

Forward a received share to an allowlisted destination, save it as a searchable note, or discard it (owner-only). Forwarding re-shares Frecency's own copy; the sender's URI grant is never forwarded. Streams are never auto-forwarded.

Ordinary command: `shareInboxManage`. [Token scope definitions](token-permissions.md#shareinboxmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shareInboxManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shareInboxManage"}))`. Lua: set `request.type = "shareInboxManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["forward", "discard", "saveNote"], "maxLength": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `destinationId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "forward",
        "discard",
        "saveNote"
      ]
    },
    "id": {
      "type": "string",
      "maxLength": 64
    },
    "destinationId": {
      "type": "string",
      "maxLength": 64
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id",
    "action"
  ]
}
```

## dikciz_share_send

Send text and/or files through ACTION_SEND/SEND_MULTIPLE to an allowlisted destination, the system chooser, or (owner only) an explicit package/component. Scoped callers must use a destinationId from the private allowlist or the chooser; explicit targets are owner-only, so a scoped grant cannot exfiltrate to an arbitrary app. URIs must be content:// or a /sdcard path; files are copied to Frecency's own outbox and re-shared under its FileProvider with a read grant — private filesDir paths are refused and sender grants are never forwarded. Requires the share bridge enabled. Explicit command.shareSend grant only.

Ordinary command: `shareSend`. [Token scope definitions](token-permissions.md#sharesend). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shareSend", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shareSend"}))`. Lua: set `request.type = "shareSend"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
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
  "type": "object",
  "properties": {
    "uris": {
      "maxItems": 8,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 2048
      }
    },
    "subject": {
      "type": "string",
      "maxLength": 512
    },
    "targetComponent": {
      "type": "string",
      "maxLength": 512
    },
    "chooserTitle": {
      "type": "string",
      "maxLength": 120
    },
    "text": {
      "type": "string",
      "maxLength": 16384
    },
    "mimeType": {
      "type": "string",
      "maxLength": 128
    },
    "destinationId": {
      "type": "string",
      "maxLength": 64
    },
    "targetPackage": {
      "type": "string",
      "maxLength": 255
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_shell

Run a command through su by default, or as the launcher app user when root is false.

Ordinary command: `shell`. [Token scope definitions](token-permissions.md#shell). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shell", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shell"}))`. Lua: set `request.type = "shell"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `command` | Yes | `string` | `Not declared` | Command run by Frecency. Root is requested by default. {"maxLength": 8192} |
| `maxOutputBytes` | No | `integer` | `65536` | Maximum combined stdout and stderr bytes. Defaults to 65536; maximum 1048576. {"minimum": 1, "maximum": 1048576} |
| `root` | No | `boolean` | `Not declared` | Run through su. Defaults to true. False runs as the launcher app user. |
| `timeoutMilliseconds` | No | `integer` | `30000` | Command timeout in milliseconds. Defaults to 30000. {"minimum": 1, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "root": {
      "description": "Run through su. Defaults to true. False runs as the launcher app user.",
      "type": "boolean"
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "description": "Command timeout in milliseconds. Defaults to 30000.",
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 1
    },
    "command": {
      "description": "Command run by Frecency. Root is requested by default.",
      "type": "string",
      "maxLength": 8192
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "maxOutputBytes": {
      "default": 65536,
      "description": "Maximum combined stdout and stderr bytes. Defaults to 65536; maximum 1048576.",
      "maximum": 1048576,
      "type": "integer",
      "minimum": 1
    }
  },
  "required": [
    "command"
  ]
}
```

## dikciz_shell_session_forget

Remove one terminal shell session and its retained output. Refuses active sessions; stop and observe completion first.

Ordinary command: `shellSessionForget`. [Token scope definitions](token-permissions.md#shellsessionforget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shellSessionForget", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shellSessionForget"}))`. Lua: set `request.type = "shellSessionForget"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_shell_session_read

Read retained shell events from an integer cursor. Follow nextCursor/hasMore; historyGap/lostEvents exposes overwritten history. Optional waitMilliseconds long-polls for an event or completion. Pages also respect the shared response-byte budget.

Ordinary command: `shellSessionRead`. [Token scope definitions](token-permissions.md#shellsessionread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shellSessionRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shellSessionRead"}))`. Lua: set `request.type = "shellSessionRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cursor` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 9223372036854775807} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `waitMilliseconds` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 30000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cursor": {
      "default": 0,
      "maximum": 9223372036854775807,
      "type": "integer",
      "minimum": 0
    },
    "waitMilliseconds": {
      "default": 0,
      "maximum": 30000,
      "type": "integer",
      "minimum": 0
    },
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_shell_session_start

Start a process-owned shell session using the existing shell-stream runner. Read incremental events from any ordinary binding, including HTML/Lua, after transport disconnects. root defaults false (app sandbox); set true only for explicit root. Output history is bounded and gaps are explicit. Sessions end with the app process.

Ordinary command: `shellSessionStart`. [Token scope definitions](token-permissions.md#shellsessionstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shellSessionStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shellSessionStart"}))`. Lua: set `request.type = "shellSessionStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `bufferBytes` | No | `integer` | `1048576` | See the complete schema below. {"minimum": 65536, "maximum": 8388608} |
| `chunkBytes` | No | `integer` | `4096` | See the complete schema below. {"minimum": 1, "maximum": 65536} |
| `command` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 8192} |
| `maximumEvents` | No | `integer` | `1024` | See the complete schema below. {"minimum": 1, "maximum": 4096} |
| `retentionMinutes` | No | `integer` | `60` | See the complete schema below. {"minimum": 1, "maximum": 1440} |
| `root` | No | `boolean` | `false` | See the complete schema below. |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "chunkBytes": {
      "default": 4096,
      "maximum": 65536,
      "type": "integer",
      "minimum": 1
    },
    "maximumEvents": {
      "default": 1024,
      "maximum": 4096,
      "type": "integer",
      "minimum": 1
    },
    "root": {
      "default": false,
      "type": "boolean"
    },
    "bufferBytes": {
      "default": 1048576,
      "maximum": 8388608,
      "type": "integer",
      "minimum": 65536
    },
    "retentionMinutes": {
      "default": 60,
      "maximum": 1440,
      "type": "integer",
      "minimum": 1
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "command": {
      "type": "string",
      "maxLength": 8192
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "command"
  ]
}
```

## dikciz_shell_session_stop

Request cancellation of one process-owned shell session. Read until active=false and inspect the terminal event. Cancellation does not roll back side effects.

Ordinary command: `shellSessionStop`. [Token scope definitions](token-permissions.md#shellsessionstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shellSessionStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shellSessionStop"}))`. Lua: set `request.type = "shellSessionStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_shell_sessions_list

List process-owned active and retained terminal shell sessions, newest first, without output contents.

Ordinary command: `shellSessionsList`. [Token scope definitions](token-permissions.md#shellsessionslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shellSessionsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shellSessionsList"}))`. Lua: set `request.type = "shellSessionsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_shell_stream

Stream command output through SSE log notifications. Opt in with params._meta io.modelcontextprotocol/logLevel=info. timeoutMilliseconds=0 runs until cancellation. Root defaults to true; set false for app permissions.

Ordinary command: `shellStream`. [Token scope definitions](token-permissions.md#shellstream). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shellStream", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shellStream"}))`. Lua: set `request.type = "shellStream"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `chunkBytes` | No | `integer` | `4096` | Maximum bytes per output chunk. Output is base64 encoded without a total output limit. {"minimum": 1, "maximum": 65536} |
| `command` | Yes | `string` | `Not declared` | Command run by Frecency. Root is requested by default. {"maxLength": 8192} |
| `root` | No | `boolean` | `Not declared` | Run through su. Defaults to true. False runs as the launcher app user. |
| `timeoutMilliseconds` | No | `integer` | `0` | Deadline in milliseconds. Zero, the default, keeps streaming until stopped or disconnected. {"minimum": 0, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "chunkBytes": {
      "default": 4096,
      "description": "Maximum bytes per output chunk. Output is base64 encoded without a total output limit.",
      "maximum": 65536,
      "type": "integer",
      "minimum": 1
    },
    "root": {
      "description": "Run through su. Defaults to true. False runs as the launcher app user.",
      "type": "boolean"
    },
    "timeoutMilliseconds": {
      "default": 0,
      "description": "Deadline in milliseconds. Zero, the default, keeps streaming until stopped or disconnected.",
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "command": {
      "description": "Command run by Frecency. Root is requested by default.",
      "type": "string",
      "maxLength": 8192
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "command"
  ]
}
```

## dikciz_shell_stream_stop

Stop a stream owned by the same MCP session.

Ordinary command: `shellStreamStop`. [Token scope definitions](token-permissions.md#shellstreamstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shellStreamStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shellStreamStop"}))`. Lua: set `request.type = "shellStreamStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `streamId` | Yes | `string` | `Not declared` | Stream UUID from the started notification. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "description": "Stream UUID from the started notification.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_shizuku_status

Read Shizuku bridge status: not_installed, not_running, permission_required, ready, disabled_by_owner, version_unsupported or root_server_refused, with server uid/mode for owner and privileged.read holders. Shizuku is never auto-started; not running after a reboot is normal. Needs privileged.read or the explicit command.shizukuStatus grant. Works in safe mode.

Ordinary command: `shizukuStatus`. [Token scope definitions](token-permissions.md#shizukustatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shizukuStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shizukuStatus"}))`. Lua: set `request.type = "shizukuStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_shortcut_launch

Launch one app shortcut via LauncherApps.startShortcut, re-checking shortcut-host permission and hidden authority at launch time. Explicit command.shortcutLaunch grant or apps.launch.v2; scripts need commandShortcuts.

Ordinary command: `shortcutLaunch`. [Token scope definitions](token-permissions.md#shortcutlaunch). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shortcutLaunch", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shortcutLaunch"}))`. Lua: set `request.type = "shortcutLaunch"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `shortcutId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "shortcutId": {
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName",
    "shortcutId"
  ]
}
```

## dikciz_shortcut_pin

Pin or unpin one app shortcut for this launcher via LauncherApps.pinShortcuts (shortcut-host permission required). Pinned state is Android state; the catalogue reports it. Explicit command.shortcutPin grant only.

Ordinary command: `shortcutPin`. [Token scope definitions](token-permissions.md#shortcutpin). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("shortcutPin", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "shortcutPin"}))`. Lua: set `request.type = "shortcutPin"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `packageName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 255} |
| `pinned` | No | `boolean` | `true` | See the complete schema below. |
| `shortcutId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "pinned": {
      "default": true,
      "type": "boolean"
    },
    "packageName": {
      "type": "string",
      "maxLength": 255
    },
    "shortcutId": {
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "packageName",
    "shortcutId"
  ]
}
```

## dikciz_sim_list

Read active SIM subscriptions and own phone numbers directly, without opening Settings. Returns subscriptionId, slotIndex, displayName, carrierName, nullable phoneNumber and phoneNumberStatus (available, unavailable, permission_required, access_denied or unsupported), plus defaultSmsSubscriptionId and phoneNumberPermissionGranted. Requires READ_PHONE_STATE; numbers additionally need READ_PHONE_NUMBERS. Missing number permission preserves SIM metadata and returns targeted permissionRequest; autoRequestPermissions opts into owner review. Android may not supply a number. Follow hasMore for pagination.

Ordinary command: `simList`. [Token scope definitions](token-permissions.md#simlist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("simList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "simList"}))`. Lua: set `request.type = "simList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_sms_send

Submit an SMS through Android SmsManager. Required idempotencyKey prevents duplicate sends across retries and launcher restarts. Poll smsStatus for sent and delivery outcomes; accepted is not sent. Select a SIM explicitly when there is no default.

Ordinary command: `smsSend`. [Token scope definitions](token-permissions.md#smssend). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("smsSend", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "smsSend"}))`. Lua: set `request.type = "smsSend"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `body` | Yes | `string` | `Not declared` | SMS body. Android splits multipart messages. {"maxLength": 4096} |
| `idempotencyKey` | Yes | `string` | `Not declared` | Unique caller key. Reusing it with different content fails. Retained until app data is cleared. {"maxLength": 80} |
| `recipient` | Yes | `string` | `Not declared` | Dialable phone number. Spaces, parentheses, dots and hyphens are normalized. {"maxLength": 64} |
| `subscriptionId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "idempotencyKey": {
      "description": "Unique caller key. Reusing it with different content fails. Retained until app data is cleared.",
      "type": "string",
      "maxLength": 80
    },
    "recipient": {
      "description": "Dialable phone number. Spaces, parentheses, dots and hyphens are normalized.",
      "type": "string",
      "maxLength": 64
    },
    "body": {
      "description": "SMS body. Android splits multipart messages.",
      "type": "string",
      "maxLength": 4096
    },
    "subscriptionId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "idempotencyKey",
    "recipient",
    "body"
  ]
}
```

## dikciz_sms_status

Read the persisted state for an SMS submitted by Frecency, without returning its recipient or body. Delivery remains unknown until a carrier callback arrives.

Ordinary command: `smsStatus`. [Token scope definitions](token-permissions.md#smsstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("smsStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "smsStatus"}))`. Lua: set `request.type = "smsStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `idempotencyKey` | Yes | `string` | `Not declared` | Key from smsSend. {"maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "idempotencyKey": {
      "description": "Key from smsSend.",
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "idempotencyKey"
  ]
}
```

## dikciz_snapshot

Read the current semantic launcher UI tree.

Ordinary command: `snapshot`. [Token scope definitions](token-permissions.md#snapshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("snapshot", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "snapshot"}))`. Lua: set `request.type = "snapshot"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_sos_control

arm starts missed-check-in monitoring; trigger starts the configured cancellation grace; checkIn resets the deadline; cancel stops future sends. arm/trigger require confirm=true, SMS, precise location and notification access. Foreground start required. Android can delay alarms or stop execution. On reboot, an armed run needs owner review. No emergency service is called.

Ordinary command: `sosControl`. [Token scope definitions](token-permissions.md#soscontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sosControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sosControl"}))`. Lua: set `request.type = "sosControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["arm", "trigger", "checkIn", "cancel"], "minLength": 1, "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirm` | No | `boolean` | `Not declared` | See the complete schema below. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "type": "boolean"
    },
    "action": {
      "minLength": 1,
      "type": "string",
      "maxLength": 16,
      "enum": [
        "arm",
        "trigger",
        "checkIn",
        "cancel"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_sos_plan_save

Save an inactive SOS plan with exact recipient phone numbers, message template and bounded check-in/update timings. Does not arm or send. Tokens: {location}, {accuracyMeters}, {timestamp}. Cancel an active run before editing. Contacts are never modified.

Ordinary command: `sosPlanSave`. [Token scope definitions](token-permissions.md#sosplansave). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sosPlanSave", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sosPlanSave"}))`. Lua: set `request.type = "sosPlanSave"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `checkInSeconds` | No | `integer` | `3600` | See the complete schema below. {"minimum": 60, "maximum": 604800} |
| `contacts` | Yes | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 10} |
| `graceSeconds` | No | `integer` | `60` | See the complete schema below. {"minimum": 5, "maximum": 3600} |
| `maximumUpdates` | No | `integer` | `3` | See the complete schema below. {"minimum": 1, "maximum": 24} |
| `message` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 1200} |
| `subscriptionId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `updateSeconds` | No | `integer` | `600` | See the complete schema below. {"minimum": 60, "maximum": 86400} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "updateSeconds": {
      "default": 600,
      "maximum": 86400,
      "type": "integer",
      "minimum": 60
    },
    "checkInSeconds": {
      "default": 3600,
      "maximum": 604800,
      "type": "integer",
      "minimum": 60
    },
    "maximumUpdates": {
      "default": 3,
      "maximum": 24,
      "type": "integer",
      "minimum": 1
    },
    "message": {
      "minLength": 1,
      "type": "string",
      "maxLength": 1200
    },
    "subscriptionId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "contacts": {
      "minItems": 1,
      "maxItems": 10,
      "type": "array",
      "items": {
        "additionalProperties": false,
        "type": "object",
        "properties": {
          "address": {
            "minLength": 1,
            "type": "string",
            "maxLength": 64
          },
          "label": {
            "minLength": 1,
            "type": "string",
            "maxLength": 80
          }
        },
        "required": [
          "address"
        ]
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "graceSeconds": {
      "default": 60,
      "maximum": 3600,
      "type": "integer",
      "minimum": 5
    }
  },
  "required": [
    "contacts"
  ]
}
```

## dikciz_sos_preview

Preview exact contacts, message and available cached location without sending or arming.

Ordinary command: `sosPreview`. [Token scope definitions](token-permissions.md#sospreview). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sosPreview", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sosPreview"}))`. Lua: set `request.type = "sosPreview"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_sos_status

Read the saved SOS plan, durable run state, deadline and idempotency keys for smsStatus delivery inspection. Accepted updates are not confirmed delivery. warning reports observed countdown presentation, unlocked-screen visibility, remainingSeconds, alarmVolume and speechState. Warning audio follows Android volume/DND and never proves the owner heard it.

Ordinary command: `sosStatus`. [Token scope definitions](token-permissions.md#sosstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("sosStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "sosStatus"}))`. Lua: set `request.type = "sosStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_languages

Query the selected recognition provider for paginated installed, pending, downloadable on-device and online languages. Android 13+. No microphone capture. Provider support and errors are explicit.

Ordinary command: `speechLanguages`. [Token scope definitions](token-permissions.md#speechlanguages). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechLanguages", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechLanguages"}))`. Lua: set `request.type = "speechLanguages"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `language` | No | `string` | `Not declared` | BCP-47 recognition language; inventory can depend on this request. {"maxLength": 64} |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `mode` | No | `string` | `Not declared` | onDevice by default; system explicitly selects the installed system provider. {"enum": ["onDevice", "system"], "maxLength": 16} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mode": {
      "description": "onDevice by default; system explicitly selects the installed system provider.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "onDevice",
        "system"
      ]
    },
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "language": {
      "description": "BCP-47 recognition language; inventory can depend on this request.",
      "type": "string",
      "maxLength": 64
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_model_download

Explicitly request recognition-model download and wait for available/scheduled/error. May use network data and Android owner confirmation. Android 14+. Scheduled does not mean available. Timeout cannot cancel provider work. Poll speechModelStatus for progress while this request runs.

Ordinary command: `speechModelDownload`. [Token scope definitions](token-permissions.md#speechmodeldownload). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechModelDownload", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechModelDownload"}))`. Lua: set `request.type = "speechModelDownload"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `language` | Yes | `string` | `Not declared` | BCP-47 recognition language; inventory can depend on this request. {"maxLength": 64} |
| `mode` | No | `string` | `Not declared` | onDevice by default; system explicitly selects the installed system provider. {"enum": ["onDevice", "system"], "maxLength": 16} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mode": {
      "description": "onDevice by default; system explicitly selects the installed system provider.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "onDevice",
        "system"
      ]
    },
    "language": {
      "description": "BCP-47 recognition language; inventory can depend on this request.",
      "type": "string",
      "maxLength": 64
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "language"
  ]
}
```

## dikciz_speech_model_status

Read current/last process-owned model request and provider progress. Does not resume observation after timeout, scheduled callback or process death.

Ordinary command: `speechModelStatus`. [Token scope definitions](token-permissions.md#speechmodelstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechModelStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechModelStatus"}))`. Lua: set `request.type = "speechModelStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `sessionId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "sessionId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_recognition_status

Discover Android speech recognition and strict on-device availability without recording. Reports whether recognition is active.

Ordinary command: `speechRecognitionStatus`. [Token scope definitions](token-permissions.md#speechrecognitionstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechRecognitionStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechRecognitionStatus"}))`. Lua: set `request.type = "speechRecognitionStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_recognition_stop

Cancel the active speech recognition request and destroy its Android recognizer. Returns idle when no request is active.

Ordinary command: `speechRecognitionStop`. [Token scope definitions](token-permissions.md#speechrecognitionstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechRecognitionStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechRecognitionStop"}))`. Lua: set `request.type = "speechRecognitionStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_recognize

Recognize microphone speech and return text, alternatives and confidence. mode defaults to onDevice, which never falls back to a network recognizer. system explicitly allows the installed service to use its network backend. Requires microphone permission and foreground eligibility. Use speechRecognitionStop to cancel.

Ordinary command: `speechRecognize`. [Token scope definitions](token-permissions.md#speechrecognize). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechRecognize", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechRecognize"}))`. Lua: set `request.type = "speechRecognize"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `language` | No | `string` | `Not declared` | BCP-47 language tag, for example en-US; defaults to device language. {"maxLength": 64} |
| `mode` | No | `string` | `Not declared` | onDevice or system. {"enum": ["onDevice", "system"], "maxLength": 16} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mode": {
      "description": "onDevice or system.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "onDevice",
        "system"
      ]
    },
    "language": {
      "description": "BCP-47 language tag, for example en-US; defaults to device language.",
      "type": "string",
      "maxLength": 64
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_speak

Speak text through the Android text-to-speech engine and device audio output. Returns only after synthesis completes. Does not inject speech into cellular calls.

Ordinary command: `speechSpeak`. [Token scope definitions](token-permissions.md#speechspeak). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechSpeak", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechSpeak"}))`. Lua: set `request.type = "speechSpeak"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `language` | No | `string` | `Not declared` | BCP-47 language; defaults to engine selection. {"maxLength": 64} |
| `pitchPercent` | No | `integer` | `100` | See the complete schema below. {"minimum": 25, "maximum": 400} |
| `ratePercent` | No | `integer` | `100` | See the complete schema below. {"minimum": 25, "maximum": 400} |
| `text` | Yes | `string` | `Not declared` | Text spoken by the phone. {"maxLength": 2000} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |
| `voiceName` | No | `string` | `Not declared` | Exact name from speechVoices. Voice selection takes precedence over language. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "ratePercent": {
      "default": 100,
      "maximum": 400,
      "type": "integer",
      "minimum": 25
    },
    "voiceName": {
      "description": "Exact name from speechVoices. Voice selection takes precedence over language.",
      "type": "string",
      "maxLength": 256
    },
    "language": {
      "description": "BCP-47 language; defaults to engine selection.",
      "type": "string",
      "maxLength": 64
    },
    "pitchPercent": {
      "default": 100,
      "maximum": 400,
      "type": "integer",
      "minimum": 25
    },
    "text": {
      "description": "Text spoken by the phone.",
      "type": "string",
      "maxLength": 2000
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "text"
  ]
}
```

## dikciz_speech_stop

Stop active Frecency text-to-speech output. The original request returns speech_cancelled. Idle is explicit.

Ordinary command: `speechStop`. [Token scope definitions](token-permissions.md#speechstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechStop"}))`. Lua: set `request.type = "speechStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_stream_forget

Remove one completed speech stream and its replayed transcripts. Active sessions must stop first.

Ordinary command: `speechStreamForget`. [Token scope definitions](token-permissions.md#speechstreamforget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechStreamForget", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechStreamForget"}))`. Lua: set `request.type = "speechStreamForget"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_speech_stream_read

Read bounded partial/final speech events with exclusive cursor, historyGap, lostEvents and terminal state. Does not start capture. Retained in memory for five minutes after completion. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `speechStreamRead`. [Token scope definitions](token-permissions.md#speechstreamread). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechStreamRead", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechStreamRead"}))`. Lua: set `request.type = "speechStreamRead"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cursor` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 9007199254740991} |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `waitMilliseconds` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 30000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cursor": {
      "maximum": 9007199254740991,
      "type": "integer",
      "minimum": 0
    },
    "waitMilliseconds": {
      "maximum": 30000,
      "type": "integer",
      "minimum": 0
    },
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_speech_stream_start

Start foreground microphone speech recognition with partial-result replay. Requires Android microphone access and a recognition provider. Accepted is not recognized; read state/events. Provider may emit only a final result. No automatic fallback from onDevice to system.

Ordinary command: `speechStreamStart`. [Token scope definitions](token-permissions.md#speechstreamstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechStreamStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechStreamStart"}))`. Lua: set `request.type = "speechStreamStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `language` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 64} |
| `mode` | No | `string` | `"onDevice"` | See the complete schema below. {"enum": ["onDevice", "system"], "maxLength": 16} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1000, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "mode": {
      "default": "onDevice",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "onDevice",
        "system"
      ]
    },
    "language": {
      "type": "string",
      "maxLength": 64
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1000
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_stream_stop

Stop one owned speech session and report actual cleanup state. Does not cancel another session. Requires the matching explicit operation grant for scoped remote clients.

Ordinary command: `speechStreamStop`. [Token scope definitions](token-permissions.md#speechstreamstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechStreamStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechStreamStop"}))`. Lua: set `request.type = "speechStreamStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `streamId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "streamId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "streamId"
  ]
}
```

## dikciz_speech_streams_list

List at most four retained speech streams without transcript payloads.

Ordinary command: `speechStreamsList`. [Token scope definitions](token-permissions.md#speechstreamslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechStreamsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechStreamsList"}))`. Lua: set `request.type = "speechStreamsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_speech_synthesize

Synthesize text into a saved WAV audio file without playing it. Shares voice, language, rate, pitch, timeout and cancellation with speechSpeak. Read the saved path through fileRead/download.

Ordinary command: `speechSynthesize`. [Token scope definitions](token-permissions.md#speechsynthesize). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechSynthesize", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechSynthesize"}))`. Lua: set `request.type = "speechSynthesize"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `language` | No | `string` | `Not declared` | BCP-47 language; defaults to engine selection. {"maxLength": 64} |
| `pitchPercent` | No | `integer` | `100` | See the complete schema below. {"minimum": 25, "maximum": 400} |
| `ratePercent` | No | `integer` | `100` | See the complete schema below. {"minimum": 25, "maximum": 400} |
| `text` | Yes | `string` | `Not declared` | Text spoken by the phone. {"maxLength": 2000} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |
| `voiceName` | No | `string` | `Not declared` | Exact name from speechVoices. Voice selection takes precedence over language. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "ratePercent": {
      "default": 100,
      "maximum": 400,
      "type": "integer",
      "minimum": 25
    },
    "voiceName": {
      "description": "Exact name from speechVoices. Voice selection takes precedence over language.",
      "type": "string",
      "maxLength": 256
    },
    "language": {
      "description": "BCP-47 language; defaults to engine selection.",
      "type": "string",
      "maxLength": 64
    },
    "pitchPercent": {
      "default": 100,
      "maximum": 400,
      "type": "integer",
      "minimum": 25
    },
    "text": {
      "description": "Text spoken by the phone.",
      "type": "string",
      "maxLength": 2000
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "text"
  ]
}
```

## dikciz_speech_voices

List voices from the installed Android TTS engine, including language, quality, latency and network requirement. Follow hasMore.

Ordinary command: `speechVoices`. [Token scope definitions](token-permissions.md#speechvoices). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("speechVoices", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "speechVoices"}))`. Lua: set `request.type = "speechVoices"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_state_diff

Diff two of your state snapshots (fromId/toId) or two client-supplied documents (from/to, each capped at 256 KiB). Stored snapshots are re-filtered under your current authority before diffing; without hidden authority, aggregate apps/notifications counts in stored snapshots null out when a hide list applies (truncated per-package detail cannot subtract a hidden package exactly). Output is capped and reports truncated plus per-cap counts. Explicit command.stateDiff grant only.

Ordinary command: `stateDiff`. [Token scope definitions](token-permissions.md#statediff). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("stateDiff", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "stateDiff"}))`. Lua: set `request.type = "stateDiff"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `from` | No | `object` | `Not declared` | See the complete schema below. |
| `fromId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |
| `to` | No | `object` | `Not declared` | See the complete schema below. |
| `toId` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "toId": {
      "type": "string",
      "maxLength": 36
    },
    "from": {
      "type": "object"
    },
    "to": {
      "type": "object"
    },
    "fromId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_state_snapshot

Capture a bounded, actor-bound state snapshot (device, launcher, foreground, notifications counts, apps) filtered by the caller's authority at capture time and re-filtered on read. Returns snapshotId and the captured sections; pass baselineId to also diff against an earlier snapshot of yours. Stored privately, capped and expiring. Explicit command.stateSnapshot grant only.

Ordinary command: `stateSnapshot`. [Token scope definitions](token-permissions.md#statesnapshot). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("stateSnapshot", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "stateSnapshot"}))`. Lua: set `request.type = "stateSnapshot"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `baselineId` | No | `string` | `Not declared` | Earlier snapshotId of yours to diff against. {"maxLength": 36} |
| `sections` | No | `array` | `Not declared` | Subset of device, launcher, foreground, notifications, apps. {"maxItems": 5} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "sections": {
      "maxItems": 5,
      "uniqueItems": true,
      "description": "Subset of device, launcher, foreground, notifications, apps.",
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 32
      }
    },
    "baselineId": {
      "description": "Earlier snapshotId of yours to diff against.",
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_system_setting

Read or write an allowlisted system setting. Set requires owner-granted Modify system settings and returns read-back.

Ordinary command: `systemSetting`. [Token scope definitions](token-permissions.md#systemsetting). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("systemSetting", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "systemSetting"}))`. Lua: set `request.type = "systemSetting"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | get or set. {"enum": ["get", "set"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `setting` | Yes | `string` | `Not declared` | brightness, automaticBrightness, automaticRotation, rotation or screenTimeoutMilliseconds. {"enum": ["brightness", "automaticBrightness", "automaticRotation", "rotation", "screenTimeoutMilliseconds"], "maxLength": 64} |
| `value` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "description": "get or set.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "get",
        "set"
      ]
    },
    "value": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "setting": {
      "description": "brightness, automaticBrightness, automaticRotation, rotation or screenTimeoutMilliseconds.",
      "type": "string",
      "maxLength": 64,
      "enum": [
        "brightness",
        "automaticBrightness",
        "automaticRotation",
        "rotation",
        "screenTimeoutMilliseconds"
      ]
    }
  },
  "required": [
    "action",
    "setting"
  ]
}
```

## dikciz_tap

Tap one actionable semantic ID.

Ordinary command: `tap`. [Token scope definitions](token-permissions.md#tap). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("tap", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "tap"}))`. Lua: set `request.type = "tap"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from dikciz_snapshot. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "semanticId": {
      "description": "Stable Frecency semantic ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "semanticId"
  ]
}
```

## dikciz_tasker_run

Run an allowlisted Tasker task by exact name via Tasker's external-access broadcast. Tasker tasks are arbitrary automation: explicit command.taskerRun grant only, no bundle; scripts need commandTasker. Only tasks on the private allowlist run, for every actor including the owner. Variables are bounded lowercase local variables. Outcome is submitted, never delivered: Tasker completion broadcasts are unauthenticated and are not trusted.

Ordinary command: `taskerRun`. [Token scope definitions](token-permissions.md#taskerrun). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("taskerRun", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "taskerRun"}))`. Lua: set `request.type = "taskerRun"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `parameters` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 8} |
| `priority` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 10} |
| `taskName` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 128} |
| `variables` | No | `object` | `Not declared` | Lowercase local variable name to string value, at most 16. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "variables": {
      "description": "Lowercase local variable name to string value, at most 16.",
      "type": "object"
    },
    "taskName": {
      "type": "string",
      "maxLength": 128
    },
    "priority": {
      "maximum": 10,
      "type": "integer",
      "minimum": 0
    },
    "parameters": {
      "maxItems": 8,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 1024
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "taskName"
  ]
}
```

## dikciz_termux_run

Run an argv-only command in Termux via the RUN_COMMAND intent. This is arbitrary code execution as the Termux user: explicit command.termuxRun grant only, no bundle, denied to widgets/custom apps; scripts need commandTermux. path must be absolute under an allowlisted root (default Termux home/prefix); no shell form, no environment map, workdir under allowlisted roots. Requires the bridge enabled on the phone, the com.termux.permission.RUN_COMMAND permission granted, and Termux allow-external-apps=true. Results return through a token-bound exactly-once PendingIntent; timeout reports outcome unknown, never success.

Ordinary command: `termuxRun`. [Token scope definitions](token-permissions.md#termuxrun). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("termuxRun", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "termuxRun"}))`. Lua: set `request.type = "termuxRun"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `args` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `background` | No | `boolean` | `true` | See the complete schema below. |
| `path` | Yes | `string` | `Not declared` | Absolute executable/script path under an allowlisted root. {"maxLength": 1024} |
| `sessionAction` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["switchToNewSessionAndOpenActivity", "keepCurrentSessionAndOpenActivity", "switchToNewSessionAndDontOpenActivity", "keepCurrentSessionAndDontOpenActivity"], "maxLength": 64} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1000, "maximum": 120000} |
| `waitForResult` | No | `boolean` | `true` | See the complete schema below. |
| `workdir` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 1024} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "args": {
      "maxItems": 64,
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 4096
      }
    },
    "path": {
      "description": "Absolute executable/script path under an allowlisted root.",
      "type": "string",
      "maxLength": 1024
    },
    "workdir": {
      "type": "string",
      "maxLength": 1024
    },
    "background": {
      "default": true,
      "type": "boolean"
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1000
    },
    "sessionAction": {
      "type": "string",
      "maxLength": 64,
      "enum": [
        "switchToNewSessionAndOpenActivity",
        "keepCurrentSessionAndOpenActivity",
        "switchToNewSessionAndDontOpenActivity",
        "keepCurrentSessionAndDontOpenActivity"
      ]
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "waitForResult": {
      "default": true,
      "type": "boolean"
    }
  },
  "required": [
    "path"
  ]
}
```

## dikciz_termux_status

Termux bridge posture: installed, version, RUN_COMMAND permission granted, bridge enabled, allowed roots, recent run registry (metadata only). allow-external-apps is unverifiable before a run and is reported as such. Explicit command.termuxStatus grant only; no bundle.

Ordinary command: `termuxStatus`. [Token scope definitions](token-permissions.md#termuxstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("termuxStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "termuxStatus"}))`. Lua: set `request.type = "termuxStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_theme_apply

Apply a themeId from dikciz_launcher_catalogue. Like the native theme picker this clears the launcher background, widget style defaults and per-widget style overrides, except overrides on locked pages and locked widgets are preserved and counted in preservedStyleOverrides. Blocked in safe mode.

Ordinary command: `themeApply`. [Token scope definitions](token-permissions.md#themeapply). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("themeApply", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "themeApply"}))`. Lua: set `request.type = "themeApply"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `themeId` | Yes | `string` | `Not declared` | Theme ID from dikciz_launcher_catalogue. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "themeId": {
      "description": "Theme ID from dikciz_launcher_catalogue.",
      "type": "string",
      "maxLength": 256
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "themeId"
  ]
}
```

## dikciz_token_lifecycle

Token lifecycle completion. action=status lists visible tokens (owner: all; scoped: self and descendants) with expiry state, days to expiry, credential age, rotation due, last used, lineage and dormant suspension. action=pruneExpired revokes expired tokens the caller may administer (optional ids subset) and reports orphaned descendants, which become effectively disabled rather than silently deleted. Rotation itself stays remoteTokens rotate (secret shown once); expiry is enforced at authentication. Explicit per-action grants only.

Ordinary command: `tokenLifecycle`. [Token scope definitions](token-permissions.md#tokenlifecycle). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("tokenLifecycle", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "tokenLifecycle"}))`. Lua: set `request.type = "tokenLifecycle"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["status", "pruneExpired"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `ids` | No | `array` | `Not declared` | See the complete schema below. {"maxItems": 512} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "action": {
      "type": "string",
      "maxLength": 16,
      "enum": [
        "status",
        "pruneExpired"
      ]
    },
    "ids": {
      "maxItems": 512,
      "uniqueItems": true,
      "type": "array",
      "items": {
        "pattern": "^[a-f0-9]{16}$",
        "type": "string",
        "maxLength": 16
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_torch_control

Observe flash-camera torch state through bounded Android callbacks or submit on/off. Unknown and unavailable are explicit. Submission does not claim physical light verification.

Ordinary command: `torchControl`. [Token scope definitions](token-permissions.md#torchcontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("torchControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "torchControl"}))`. Lua: set `request.type = "torchControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | status, on or off. {"enum": ["status", "on", "off"], "maxLength": 16} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `cameraId` | No | `string` | `Not declared` | Flash-capable camera ID; status defaults to all flash cameras. {"maxLength": 128} |
| `durationMilliseconds` | No | `integer` | `Not declared` | On only: automatically request torch off after this duration, independent of WebView timers. {"minimum": 1, "maximum": 5000} |
| `timeoutMilliseconds` | No | `integer` | `1000` | Status callback wait only. {"minimum": 1, "maximum": 5000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "durationMilliseconds": {
      "maximum": 5000,
      "description": "On only: automatically request torch off after this duration, independent of WebView timers.",
      "type": "integer",
      "minimum": 1
    },
    "cameraId": {
      "description": "Flash-capable camera ID; status defaults to all flash cameras.",
      "type": "string",
      "maxLength": 128
    },
    "action": {
      "description": "status, on or off.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "status",
        "on",
        "off"
      ]
    },
    "timeoutMilliseconds": {
      "default": 1000,
      "maximum": 5000,
      "description": "Status callback wait only.",
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_tsnet_set

Set embedded tsnet node enabled/hostname/tags. Sensitive and owner-only when enrolled; enabling an unenrolled node is phone-only. There is deliberately no auth-key field: enrolment happens on the phone. Status is dikciz_tsnet_status (diagnostics.read).

Ordinary command: `tsnetSet`. [Token scope definitions](token-permissions.md#tsnetset). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("tsnetSet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "tsnetSet"}))`. Lua: set `request.type = "tsnetSet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `enabled` | No | `boolean` | `Not declared` | See the complete schema below. |
| `hostname` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 63} |
| `tags` | No | `string` | `Not declared` | Comma-separated tag:<name> list. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "hostname": {
      "type": "string",
      "maxLength": 63
    },
    "enabled": {
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    },
    "tags": {
      "description": "Comma-separated tag:<name> list.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": []
}
```

## dikciz_tsnet_status

Embedded tsnet node status: enabled/compiledIn/supportedAbi/enrolled/running, hostname, tags, fqdn, IPs, certDomains, certReady/certError/prewarmState, handshake errors, lastError and lastStartError, and a bounded redacted log tail. The auth URL is never returned. diagnostics.read; works in safe mode. healthy requires running and certReady.

Ordinary command: `tsnetStatus`. [Token scope definitions](token-permissions.md#tsnetstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("tsnetStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "tsnetStatus"}))`. Lua: set `request.type = "tsnetStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_ui_dump

Read the current semantic launcher UI tree.

Ordinary command: `uiDump`. [Token scope definitions](token-permissions.md#uidump). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("uiDump", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "uiDump"}))`. Lua: set `request.type = "uiDump"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_undo_apply

Apply one undo entry. Requires confirm=true and expectedCurrentRevision (mandatory CAS: the structural revision you previewed against). The undo is itself journaled, so it can be undone. Restoring scripts/automation/unknown namespaces requires owner or config authority. Restored units stay inactive unless already pinned. Privileged-domain entries restore through the forward operation's gate, enrolment, selector, policy, confirmation and cap checks and are refused in safe mode. Explicit command.undoApply grant only.

Ordinary command: `undoApply`. [Token scope definitions](token-permissions.md#undoapply). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("undoApply", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "undoApply"}))`. Lua: set `request.type = "undoApply"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `allowWithoutUndo` | No | `boolean` | `false` | See the complete schema below. |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `confirm` | Yes | `boolean` | `false` | See the complete schema below. |
| `expectedCurrentRevision` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `undoId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "default": false,
      "type": "boolean"
    },
    "expectedCurrentRevision": {
      "type": "string",
      "maxLength": 80
    },
    "allowWithoutUndo": {
      "default": false,
      "type": "boolean"
    },
    "undoId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "undoId",
    "confirm",
    "expectedCurrentRevision"
  ]
}
```

## dikciz_undo_list

List undo journal entries (metadata only, never documents), including privileged-domain (Shizuku facade) entries. Non-owners see only their own entries; the owner sees all. Includes per-partition evicted counts so lost history is visible. Explicit command.undoList grant only.

Ordinary command: `undoList`. [Token scope definitions](token-permissions.md#undolist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("undoList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "undoList"}))`. Lua: set `request.type = "undoList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `actor` | No | `string` | `Not declared` | See the complete schema below. {"maxLength": 80} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "actor": {
      "type": "string",
      "maxLength": 80
    },
    "offset": {
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_undo_preview

Preview restoring one undo entry: structural config diff from current to the pre-image, appliesCleanly/diverged, and the partial-scope notes (runtime state, provider bindings, assets and activations are not restored). Privileged-domain entries preview through the Shizuku gate and enrolment checks and report mayApply. Explicit command.undoPreview grant only.

Ordinary command: `undoPreview`. [Token scope definitions](token-permissions.md#undopreview). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("undoPreview", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "undoPreview"}))`. Lua: set `request.type = "undoPreview"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `includeSource` | No | `boolean` | `false` | See the complete schema below. |
| `undoId` | Yes | `string` | `Not declared` | See the complete schema below. {"maxLength": 36} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "includeSource": {
      "default": false,
      "type": "boolean"
    },
    "undoId": {
      "type": "string",
      "maxLength": 36
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "undoId"
  ]
}
```

## dikciz_update_check

Check the owner-configured release source (GitHub releases API or JSON manifest, https, phone-configured) for a newer Frecency version. Check only: never downloads or installs. Returns current, latest, updateAvailable, releaseUrl and apkSha256 when the source publishes one; verify the digest before installing through the existing apkInstall flow. Explicit grant only (network egress).

Ordinary command: `updateCheck`. [Token scope definitions](token-permissions.md#updatecheck). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("updateCheck", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "updateCheck"}))`. Lua: set `request.type = "updateCheck"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_usage_analytics

Aggregate per-package usage over windowDays (default: configured frecency window): launches (derived from activity-resumed events), foregroundMinutes, lastUsedAt, activeDays, firstInstallTime, and trend versus the previous equal window (compareWindowDays defaults to windowDays). One row per package. Totals cover caller-visible packages before the unusedSinceDays filter (entryCount is the filtered count). Aggregates only: no raw usage events, and non-owner callers get day-coarsened lastUsedAt and firstInstallTime. unusedSinceDays keeps only apps not used for at least that many days (never-used included), with last-used known over max(windowDays, unusedSinceDays). Hidden apps are excluded unless includeHidden is true with frecency/hidden authority. Needs explicit command.usageAnalytics or apps.read.v3.

Ordinary command: `usageAnalytics`. [Token scope definitions](token-permissions.md#usageanalytics). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("usageAnalytics", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "usageAnalytics"}))`. Lua: set `request.type = "usageAnalytics"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `compareWindowDays` | No | `integer` | `Not declared` | Previous comparison window in days, 1 to 90. Defaults to windowDays. {"minimum": 1, "maximum": 90} |
| `includeHidden` | No | `boolean` | `Not declared` | Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied. |
| `limit` | No | `integer` | `512` | Maximum entries to return. Defaults to 512. {"minimum": 1, "maximum": 512} |
| `offset` | No | `integer` | `0` | Entries to skip. Defaults to 0; follow nextOffset while hasMore. {"minimum": 0, "maximum": 100000} |
| `unusedSinceDays` | No | `integer` | `Not declared` | Keep only apps unused for at least this many days, 1 to 365 (the last-used lookback bound). {"minimum": 1, "maximum": 365} |
| `windowDays` | No | `integer` | `Not declared` | Analytics window in days, 1 to 90. Defaults to the configured frecency window. {"minimum": 1, "maximum": 90} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "compareWindowDays": {
      "description": "Previous comparison window in days, 1 to 90. Defaults to windowDays.",
      "maximum": 90,
      "type": "integer",
      "minimum": 1
    },
    "offset": {
      "default": 0,
      "description": "Entries to skip. Defaults to 0; follow nextOffset while hasMore.",
      "maximum": 100000,
      "type": "integer",
      "minimum": 0
    },
    "includeHidden": {
      "description": "Include hidden apps (flagged hidden). Defaults to false. Requires frecency/hidden authority; plain apps.read/launcher.read holders are denied.",
      "type": "boolean"
    },
    "limit": {
      "default": 512,
      "description": "Maximum entries to return. Defaults to 512.",
      "maximum": 512,
      "type": "integer",
      "minimum": 1
    },
    "windowDays": {
      "description": "Analytics window in days, 1 to 90. Defaults to the configured frecency window.",
      "maximum": 90,
      "type": "integer",
      "minimum": 1
    },
    "unusedSinceDays": {
      "description": "Keep only apps unused for at least this many days, 1 to 365 (the last-used lookback bound).",
      "maximum": 365,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  }
}
```

## dikciz_usb_devices

List attached USB host devices and per-device access. Does not request USB permission or transfer bytes.

Ordinary command: `usbDevices`. [Token scope definitions](token-permissions.md#usbdevices). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("usbDevices", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "usbDevices"}))`. Lua: set `request.type = "usbDevices"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_usb_request_access

Request Android owner approval for one currently attached USB-host device. Poll usbDevices.permissionGranted, then retry explicitly. Access expires when the device disconnects.

Ordinary command: `usbRequestAccess`. [Token scope definitions](token-permissions.md#usbrequestaccess). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("usbRequestAccess", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "usbRequestAccess"}))`. Lua: set `request.type = "usbRequestAccess"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `deviceId` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "deviceId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "deviceId"
  ]
}
```

## dikciz_usb_transfer

Perform one bounded USB control or bulk transfer using owner-granted access. Use descriptors from usbDevices. Select length for input or dataBase64 for output. Connections and claimed interfaces are always released. Failed writes can have partial effects; do not retry automatically.

Ordinary command: `usbTransfer`. [Token scope definitions](token-permissions.md#usbtransfer). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("usbTransfer", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "usbTransfer"}))`. Lua: set `request.type = "usbTransfer"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `dataBase64` | No | `string` | `Not declared` | Base64 bytes for an output transfer, at most 65536 decoded bytes. {"maxLength": 87384} |
| `deviceId` | Yes | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `endpointAddress` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `index` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 65535} |
| `interfaceIndex` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `kind` | Yes | `string` | `Not declared` | control or bulk. {"enum": ["control", "bulk"], "maxLength": 16} |
| `length` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 65536} |
| `request` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `requestType` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 255} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |
| `value` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 65535} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "request": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "endpointAddress": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "requestType": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "kind": {
      "description": "control or bulk.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "control",
        "bulk"
      ]
    },
    "dataBase64": {
      "description": "Base64 bytes for an output transfer, at most 65536 decoded bytes.",
      "type": "string",
      "maxLength": 87384
    },
    "length": {
      "maximum": 65536,
      "type": "integer",
      "minimum": 0
    },
    "index": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 0
    },
    "interfaceIndex": {
      "maximum": 255,
      "type": "integer",
      "minimum": 0
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "deviceId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "value": {
      "maximum": 65535,
      "type": "integer",
      "minimum": 0
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "deviceId",
    "kind"
  ]
}
```

## dikciz_ussd_request

Send one complete numeric star/hash USSD code through Android TelephonyManager and observe its carrier response. Requires CALL_PHONE. Optional subscriptionId defaults to the voice SIM. USSD can change carrier services or incur charges. Timeout/interruption cannot cancel network work; do not repeat an uncertain request automatically. Use jobStart for reconnectable duplicate-protected submission.

Ordinary command: `ussdRequest`. [Token scope definitions](token-permissions.md#ussdrequest). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("ussdRequest", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "ussdRequest"}))`. Lua: set `request.type = "ussdRequest"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `code` | Yes | `string` | `Not declared` | Full USSD code beginning with star/hash and ending with hash; digits, star, hash and plus only. {"minLength": 2, "maxLength": 182} |
| `maximumResponseCharacters` | No | `integer` | `4096` | Maximum returned Unicode code points; responseTruncated reports shortening. {"minimum": 1, "maximum": 65536} |
| `subscriptionId` | No | `integer` | `Not declared` | See the complete schema below. {"minimum": 0, "maximum": 2147483647} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "code": {
      "minLength": 2,
      "description": "Full USSD code beginning with star/hash and ending with hash; digits, star, hash and plus only.",
      "type": "string",
      "maxLength": 182
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "subscriptionId": {
      "maximum": 2147483647,
      "type": "integer",
      "minimum": 0
    },
    "maximumResponseCharacters": {
      "default": 4096,
      "maximum": 65536,
      "description": "Maximum returned Unicode code points; responseTruncated reports shortening.",
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "code"
  ]
}
```

## dikciz_verified_action

Execute one allowlisted inner command (launcher mutations, appAction launch/appInfo, selectPage, tap/longPress/setText/scroll, accessibilityAction, notificationManage; intent owner-only) through the full grant pipeline under your actor, then poll a postcondition (foregroundPackage, launcherPage, semanticNodePresent/Absent, accessibilityNodePresent, notificationAbsent, configRevision, deviceState, packageInstalled/Absent) until it holds or timeoutMilliseconds expires. Result state is verified, unverified (observed only through a coarse/unavailable source, never claimed as proof), timeout with last observed state, or action_failed. Input injection is presence-gated: denied while keyguard-locked or phone-in-hand high confidence. Needs explicit command.verifiedAction plus the inner command and postcondition read grants; no bundle includes it.

Ordinary command: `verifiedAction`. [Token scope definitions](token-permissions.md#verifiedaction). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("verifiedAction", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "verifiedAction"}))`. Lua: set `request.type = "verifiedAction"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `object` | `Not declared` | Inner action object: {type, request} with the inner command type and its fields. |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `pollIntervalMilliseconds` | No | `integer` | `250` | Postcondition poll interval, 50 to 5000 ms. Defaults to 250. {"minimum": 50, "maximum": 5000} |
| `postcondition` | Yes | `object` | `Not declared` | Postcondition object: {kind, packageName?, pageId?, semanticId?, text?, revision?, changedFromActionStart?, field?, value?}. |
| `timeoutMilliseconds` | No | `integer` | `5000` | Postcondition timeout, 100 to 60000 ms. Defaults to 5000. {"minimum": 100, "maximum": 60000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "pollIntervalMilliseconds": {
      "default": 250,
      "description": "Postcondition poll interval, 50 to 5000 ms. Defaults to 250.",
      "maximum": 5000,
      "type": "integer",
      "minimum": 50
    },
    "action": {
      "description": "Inner action object: {type, request} with the inner command type and its fields.",
      "type": "object"
    },
    "timeoutMilliseconds": {
      "default": 5000,
      "description": "Postcondition timeout, 100 to 60000 ms. Defaults to 5000.",
      "maximum": 60000,
      "type": "integer",
      "minimum": 100
    },
    "postcondition": {
      "description": "Postcondition object: {kind, packageName?, pageId?, semanticId?, text?, revision?, changedFromActionStart?, field?, value?}.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "postcondition"
  ]
}
```

## dikciz_vibration_control

Discover vibrator and predefined-effect support; submit a bounded pulse, waveform, predefined effect or cancellation. Android settings may suppress physical vibration.

Ordinary command: `vibrationControl`. [Token scope definitions](token-permissions.md#vibrationcontrol). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("vibrationControl", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "vibrationControl"}))`. Lua: set `request.type = "vibrationControl"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | status, vibrate, waveform, effect or cancel. {"enum": ["status", "vibrate", "waveform", "effect", "cancel"], "maxLength": 16} |
| `amplitude` | No | `integer` | `-1` | See the complete schema below. {"minimum": -1, "maximum": 255} |
| `amplitudes` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 64} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `durationMilliseconds` | No | `integer` | `250` | See the complete schema below. {"minimum": 1, "maximum": 10000} |
| `effect` | No | `string` | `Not declared` | click, doubleClick, heavyClick or tick. Android may use its predefined fallback. {"maxLength": 16} |
| `timingsMilliseconds` | No | `array` | `Not declared` | See the complete schema below. {"minItems": 1, "maxItems": 64} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "durationMilliseconds": {
      "default": 250,
      "maximum": 10000,
      "type": "integer",
      "minimum": 1
    },
    "amplitudes": {
      "minItems": 1,
      "maxItems": 64,
      "type": "array",
      "items": {
        "maximum": 255,
        "type": "integer",
        "minimum": -1
      }
    },
    "amplitude": {
      "default": -1,
      "maximum": 255,
      "type": "integer",
      "minimum": -1
    },
    "effect": {
      "description": "click, doubleClick, heavyClick or tick. Android may use its predefined fallback.",
      "type": "string",
      "maxLength": 16
    },
    "action": {
      "description": "status, vibrate, waveform, effect or cancel.",
      "type": "string",
      "maxLength": 16,
      "enum": [
        "status",
        "vibrate",
        "waveform",
        "effect",
        "cancel"
      ]
    },
    "timingsMilliseconds": {
      "minItems": 1,
      "maxItems": 64,
      "type": "array",
      "items": {
        "maximum": 10000,
        "type": "integer",
        "minimum": 0
      }
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action"
  ]
}
```

## dikciz_wait_for

Wait up to a bounded interval for one semantic ID to appear in the launcher snapshot.

Ordinary command: `waitFor`. [Token scope definitions](token-permissions.md#waitfor). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("waitFor", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "waitFor"}))`. Lua: set `request.type = "waitFor"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `semanticId` | Yes | `string` | `Not declared` | Stable Frecency semantic ID from dikciz_snapshot. {"maxLength": 256} |
| `timeoutMilliseconds` | Yes | `integer` | `Not declared` | Maximum time to wait for the semantic ID, in milliseconds. {"minimum": 1, "maximum": 5000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "semanticId": {
      "description": "Stable Frecency semantic ID from dikciz_snapshot.",
      "type": "string",
      "maxLength": 256
    },
    "timeoutMilliseconds": {
      "description": "Maximum time to wait for the semantic ID, in milliseconds.",
      "maximum": 5000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    }
  },
  "required": [
    "semanticId",
    "timeoutMilliseconds"
  ]
}
```

## dikciz_wake

Wake the screen with a bounded wake lease and report screen_on only when verified, otherwise wake_requested. Rate-limited. Explicit command.wake grant only.

Ordinary command: `wake`. [Token scope definitions](token-permissions.md#wake). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wake", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wake"}))`. Lua: set `request.type = "wake"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `reason` | No | `string` | `Not declared` | Why the screen is being woken; recorded in audit metadata summary only. {"maxLength": 120} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "reason": {
      "description": "Why the screen is being woken; recorded in audit metadata summary only.",
      "type": "string",
      "maxLength": 120
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_widget_get

Read one widget by its stable H/V widget address.

Ordinary command: `widgetGet`. [Token scope definitions](token-permissions.md#widgetget). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("widgetGet", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "widgetGet"}))`. Lua: set `request.type = "widgetGet"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "widgetAddress"
  ]
}
```

## dikciz_widget_manage

Widget structure management by widgetAddress from dikciz_home_get or dikciz_widget_get. action delete: confirm true; provider widgets release their appWidgetId; the echoed title is null for a hidden placed app/provider widget without hidden authority. action patch: at least one of title, enabled, locked, style (object, or null to clear the override), component (app widgets only: retarget), displayStyle (app only: iconLabel, button, buttonIconLabel), components (appGroup only: 1 to 32 unique components in display order). Title patch also renames provider widgets. Fields invalid for the widget type are rejected. action saveToLibrary: HTML widgets only, packageId names the template; replacing an existing package needs confirm true. A locked page or widget refuses delete and patch, except a patch whose only field is locked false. Blocked in safe mode.

Ordinary command: `widgetManage`. [Token scope definitions](token-permissions.md#widgetmanage). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("widgetManage", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "widgetManage"}))`. Lua: set `request.type = "widgetManage"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | One of delete, patch, or saveToLibrary. {"enum": ["delete", "patch", "saveToLibrary"], "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `component` | No | `string` | `Not declared` | Flattened Android component from dikciz_app_catalogue, such as com.example/com.example.MainActivity. {"maxLength": 512} |
| `components` | No | `array` | `Not declared` | Required for appGroup. Unique Android component strings from dikciz_app_catalogue, in display order. {"minItems": 1, "maxItems": 32} |
| `confirm` | No | `boolean` | `Not declared` | Must be true for destructive actions (page/widget delete, replacing a library package). |
| `displayStyle` | No | `string` | `Not declared` | App widget display style: iconLabel, button, or buttonIconLabel. {"maxLength": 32} |
| `enabled` | No | `boolean` | `Not declared` | New enabled state for widgetManage patch. |
| `locked` | No | `boolean` | `Not declared` | New lock state. Required for pageManage lock; optional patch field for widgetManage. |
| `packageId` | No | `string` | `Not declared` | Widget-library template package ID from dikciz_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package. {"maxLength": 80} |
| `style` | No | `object` | `Not declared` | Widget style override object in configuration style shape, or null to clear it. See dikciz_widget_get style output. |
| `title` | No | `string` | `Not declared` | Optional appGroup label. Omit it to use the default label. {"maxLength": 8192} |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "confirm": {
      "description": "Must be true for destructive actions (page/widget delete, replacing a library package).",
      "type": "boolean"
    },
    "displayStyle": {
      "description": "App widget display style: iconLabel, button, or buttonIconLabel.",
      "type": "string",
      "maxLength": 32
    },
    "component": {
      "description": "Flattened Android component from dikciz_app_catalogue, such as com.example/com.example.MainActivity.",
      "type": "string",
      "maxLength": 512
    },
    "components": {
      "minItems": 1,
      "maxItems": 32,
      "description": "Required for appGroup. Unique Android component strings from dikciz_app_catalogue, in display order.",
      "type": "array",
      "items": {
        "type": "string",
        "maxLength": 512
      }
    },
    "packageId": {
      "description": "Widget-library template package ID from dikciz_launcher_catalogue. For addWidget it instantiates the template; for widgetManage saveToLibrary it names the saved package.",
      "type": "string",
      "maxLength": 80
    },
    "action": {
      "description": "One of delete, patch, or saveToLibrary.",
      "type": "string",
      "maxLength": 32,
      "enum": [
        "delete",
        "patch",
        "saveToLibrary"
      ]
    },
    "style": {
      "description": "Widget style override object in configuration style shape, or null to clear it. See dikciz_widget_get style output.",
      "type": "object"
    },
    "title": {
      "description": "Optional appGroup label. Omit it to use the default label.",
      "type": "string",
      "maxLength": 8192
    },
    "locked": {
      "description": "New lock state. Required for pageManage lock; optional patch field for widgetManage.",
      "type": "boolean"
    },
    "enabled": {
      "description": "New enabled state for widgetManage patch.",
      "type": "boolean"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "action",
    "widgetAddress"
  ]
}
```

## dikciz_widget_move

Move one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

Ordinary command: `widgetMove`. [Token scope definitions](token-permissions.md#widgetmove). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("widgetMove", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "widgetMove"}))`. Lua: set `request.type = "widgetMove"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `cell` | Yes | `object` | `Not declared` | Grid rectangle with column, row, columnSpan, and rowSpan. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cell": {
      "description": "Grid rectangle with column, row, columnSpan, and rowSpan.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "widgetAddress",
    "cell"
  ]
}
```

## dikciz_widget_resize

Resize one widget to an explicit grid rectangle. Rejects with grid_collision or grid_bounds and writes nothing.

Ordinary command: `widgetResize`. [Token scope definitions](token-permissions.md#widgetresize). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("widgetResize", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "widgetResize"}))`. Lua: set `request.type = "widgetResize"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation. |
| `cell` | Yes | `object` | `Not declared` | Grid rectangle with column, row, columnSpan, and rowSpan. |
| `widgetAddress` | Yes | `string` | `Not declared` | Stable Frecency widget address in 1H2V-widget-id form. {"maxLength": 256} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "cell": {
      "description": "Grid rectangle with column, row, columnSpan, and rowSpan.",
      "type": "object"
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Show owner permission recovery when required. Defaults to false; explicit permission-request tools always ask. Never grants access or retries an operation.",
      "type": "boolean"
    },
    "widgetAddress": {
      "description": "Stable Frecency widget address in 1H2V-widget-id form.",
      "type": "string",
      "maxLength": 256
    }
  },
  "required": [
    "widgetAddress",
    "cell"
  ]
}
```

## dikciz_wifi_connection_start

Request an owner-approved local-only Wi-Fi connection and retain its callback. Android may reject or time out. Poll wifiConnectionStatus. A returned networkHandle identifies this process-scoped network; the phone's default internet route is not changed. Start with Frecency foreground.

Ordinary command: `wifiConnectionStart`. [Token scope definitions](token-permissions.md#wificonnectionstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiConnectionStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiConnectionStart"}))`. Lua: set `request.type = "wifiConnectionStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `maximumDurationMilliseconds` | No | `integer` | `300000` | See the complete schema below. {"minimum": 1000, "maximum": 3600000} |
| `passphrase` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 63} |
| `security` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["open", "wpa2", "wpa3"], "minLength": 1, "maxLength": 16} |
| `ssid` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 32} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1000, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "security": {
      "minLength": 1,
      "type": "string",
      "maxLength": 16,
      "enum": [
        "open",
        "wpa2",
        "wpa3"
      ]
    },
    "maximumDurationMilliseconds": {
      "default": 300000,
      "maximum": 3600000,
      "type": "integer",
      "minimum": 1000
    },
    "passphrase": {
      "minLength": 1,
      "type": "string",
      "maxLength": 63
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1000
    },
    "ssid": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "ssid"
  ]
}
```

## dikciz_wifi_connection_status

Read actual callback state for a network request or Android save approval; does not connect.

Ordinary command: `wifiConnectionStatus`. [Token scope definitions](token-permissions.md#wificonnectionstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiConnectionStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiConnectionStatus"}))`. Lua: set `request.type = "wifiConnectionStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_wifi_connection_stop

Release the exact local network request; does not remove saved Wi-Fi networks.

Ordinary command: `wifiConnectionStop`. [Token scope definitions](token-permissions.md#wificonnectionstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiConnectionStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiConnectionStop"}))`. Lua: set `request.type = "wifiConnectionStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_wifi_connections_list

List retained local network/hotspot requests with pagination. Hotspot credentials require full owner access or this explicit command grant.

Ordinary command: `wifiConnectionsList`. [Token scope definitions](token-permissions.md#wificonnectionslist). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiConnectionsList", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiConnectionsList"}))`. Lua: set `request.type = "wifiConnectionsList"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_wifi_hotspot_start

Start a bounded Android local-only hotspot while foreground. Android selects SSID/passphrase and can reject the request. Poll wifiHotspotStatus. This does not enable cellular internet tethering, which ordinary apps cannot silently control.

Ordinary command: `wifiHotspotStart`. [Token scope definitions](token-permissions.md#wifihotspotstart). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiHotspotStart", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiHotspotStart"}))`. Lua: set `request.type = "wifiHotspotStart"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `maximumDurationMilliseconds` | No | `integer` | `300000` | See the complete schema below. {"minimum": 1000, "maximum": 3600000} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1000, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "maximumDurationMilliseconds": {
      "default": 300000,
      "maximum": 3600000,
      "type": "integer",
      "minimum": 1000
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1000
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_wifi_hotspot_status

Read retained local-only hotspot state and credentials with full owner access or this explicit command grant. Starting requires wifiHotspotStart.

Ordinary command: `wifiHotspotStatus`. [Token scope definitions](token-permissions.md#wifihotspotstatus). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiHotspotStatus", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiHotspotStatus"}))`. Lua: set `request.type = "wifiHotspotStatus"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_wifi_hotspot_stop

Close an exact local-only hotspot reservation.

Ordinary command: `wifiHotspotStop`. [Token scope definitions](token-permissions.md#wifihotspotstop). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiHotspotStop", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiHotspotStop"}))`. Lua: set `request.type = "wifiHotspotStop"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `id` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 80} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "id": {
      "minLength": 1,
      "type": "string",
      "maxLength": 80
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "id"
  ]
}
```

## dikciz_wifi_networks_configure

Suggest a Wi-Fi network, remove this app's suggestions by SSID, or ask Android to save a network. Suggestions are not saved networks and never prove a connection. save requires owner approval and exposes its result through wifiConnectionStatus. Credentials are not logged or stored in public configuration.

Ordinary command: `wifiNetworksConfigure`. [Token scope definitions](token-permissions.md#wifinetworksconfigure). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiNetworksConfigure", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiNetworksConfigure"}))`. Lua: set `request.type = "wifiNetworksConfigure"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `action` | Yes | `string` | `Not declared` | See the complete schema below. {"enum": ["suggest", "removeSuggestion", "save"], "minLength": 1, "maxLength": 32} |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `passphrase` | No | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 63} |
| `security` | No | `string` | `Not declared` | See the complete schema below. {"enum": ["open", "wpa2", "wpa3"], "minLength": 1, "maxLength": 16} |
| `ssid` | Yes | `string` | `Not declared` | See the complete schema below. {"minLength": 1, "maxLength": 32} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "security": {
      "minLength": 1,
      "type": "string",
      "maxLength": 16,
      "enum": [
        "open",
        "wpa2",
        "wpa3"
      ]
    },
    "action": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32,
      "enum": [
        "suggest",
        "removeSuggestion",
        "save"
      ]
    },
    "passphrase": {
      "minLength": 1,
      "type": "string",
      "maxLength": 63
    },
    "ssid": {
      "minLength": 1,
      "type": "string",
      "maxLength": 32
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": [
    "action",
    "ssid"
  ]
}
```

## dikciz_wifi_scan

Request an Android Wi-Fi scan, wait for an updated-results broadcast and return the paginated cache with per-result freshness. Android can throttle or reject scans. Completion broadcasts are global, not caller-specific. Timeout releases the receiver but cannot cancel the platform scan. Fine location and enabled location services are required.

Ordinary command: `wifiScan`. [Token scope definitions](token-permissions.md#wifiscan). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiScan", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiScan"}))`. Lua: set `request.type = "wifiScan"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |
| `timeoutMilliseconds` | No | `integer` | `30000` | See the complete schema below. {"minimum": 1, "maximum": 120000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "timeoutMilliseconds": {
      "default": 30000,
      "maximum": 120000,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```

## dikciz_wifi_scan_results

Read cached Wi-Fi scan results with Android timestamps. Requires location access; does not initiate a scan or connect.

Ordinary command: `wifiScanResults`. [Token scope definitions](token-permissions.md#wifiscanresults). [Result envelope and task guides](developer-manual.md#result-contract).

WebView invocation: `await dikciz.command("wifiScanResults", fields)`. Headless JavaScript: `context.request(Object.assign({}, fields, {type: "wifiScanResults"}))`. Lua: set `request.type = "wifiScanResults"`, then call `context.request(request)`. `fields`/`request` must contain the required parameters below. WebView `command` unwraps `result`; backend requests return the complete response envelope. [JavaScript methods](javascript-api.md) and [Lua types and errors](lua-api.md).

| Parameter | Required | Type | Default | Definition and bounds |
| --- | --- | --- | --- | --- |
| `autoRequestPermissions` | No | `boolean` | `false` | Ask the owner to grant missing Android access. Never grants access or retries automatically. |
| `limit` | No | `integer` | `50` | See the complete schema below. {"minimum": 1, "maximum": 200} |
| `offset` | No | `integer` | `0` | See the complete schema below. {"minimum": 0, "maximum": 1000000} |



```json
{
  "additionalProperties": false,
  "type": "object",
  "properties": {
    "offset": {
      "default": 0,
      "maximum": 1000000,
      "type": "integer",
      "minimum": 0
    },
    "limit": {
      "default": 50,
      "maximum": 200,
      "type": "integer",
      "minimum": 1
    },
    "autoRequestPermissions": {
      "default": false,
      "description": "Ask the owner to grant missing Android access. Never grants access or retries automatically.",
      "type": "boolean"
    }
  },
  "required": []
}
```
