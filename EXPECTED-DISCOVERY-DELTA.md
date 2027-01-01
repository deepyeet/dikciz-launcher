# Expected discovery delta

Capture baseline: `53e6ac5c`, 195 tools, 350 registry cells. Expected after capture: 196 tools, 356 registry cells. The captured file is unchanged until the post-install capture; this list is the complete expected difference, with no remainder in either direction.

Capture procedure: `docs/discovery-capture-runbook.md`. The JVM synthetic dump must not be used to close this delta.

## List A — capture-visible

### New tool / command type

- `frecency_find_act` / `findAct` — PA4.

### Input fields

| Field | Unit | Discovery-change line |
|---|---|---|
| `frecency_snapshot.compact` | PA3 | discovery change: frecency_snapshot.compact, frecency_snapshot.sinceFingerprint, frecency_accessibility_snapshot.compact, frecency_accessibility_snapshot.sinceFingerprint |
| `frecency_snapshot.sinceFingerprint` | PA3 | discovery change: frecency_snapshot.compact, frecency_snapshot.sinceFingerprint, frecency_accessibility_snapshot.compact, frecency_accessibility_snapshot.sinceFingerprint |
| `frecency_accessibility_snapshot.compact` | PA3 | discovery change: frecency_snapshot.compact, frecency_snapshot.sinceFingerprint, frecency_accessibility_snapshot.compact, frecency_accessibility_snapshot.sinceFingerprint |
| `frecency_accessibility_snapshot.sinceFingerprint` | PA3 | discovery change: frecency_snapshot.compact, frecency_snapshot.sinceFingerprint, frecency_accessibility_snapshot.compact, frecency_accessibility_snapshot.sinceFingerprint |
| `frecency_sequence.failureSnapshot` | PA5 | discovery change: frecency_sequence.failureSnapshot, frecency_sequence step findAct, result fields checkpoints, lastActionVerified |
| `frecency_sequence step findAct` | PA5 | discovery change: frecency_sequence.failureSnapshot, frecency_sequence step findAct, result fields checkpoints, lastActionVerified |
| `frecency_find_act.packageName` | PA4 | discovery change: new tool frecency_find_act; new permission name command.findAct |
| `frecency_find_act.find` | PA4 | discovery change: new tool frecency_find_act; new permission name command.findAct |
| `frecency_find_act.action` | PA4 | discovery change: new tool frecency_find_act; new permission name command.findAct |
| `frecency_find_act.expect` | PA4 | discovery change: new tool frecency_find_act; new permission name command.findAct |
| `frecency_find_act.expectFingerprint` | PA4 | discovery change: new tool frecency_find_act; new permission name command.findAct |
| `frecency_find_act.timeoutMs` | PA4 | discovery change: new tool frecency_find_act; new permission name command.findAct |
| `frecency_chrome_set.dockShowReasons` | SURF-CFG | discovery change in gate report: dockShowReasons chrome switch |
| `frecency_chrome_set.topSearchBar` | P4 | discovery change in gate report: topSearchBar chrome switch |
| `frecency_chrome_set.notificationDots` | PL-9.1 | discovery change: notificationDots chrome switch |
| `frecency_frecency_update.newInstallBoostEnabled` | SURF-CFG | discovery change in gate report: newInstallBoostEnabled frecency switch |
| `frecency_widget_manage.ranking` | SURF-CFG/P4 | discovery change in gate report: suggestions widget ranking dynamic |
| `frecency_widget_manage.layoutMode` | P4 | discovery change in gate report: suggestions widget layoutMode grid |
| `frecency_widget_manage.maxCount` | P4 | discovery change in gate report: suggestions widget maxCount 1 to 12 with layoutMode grid |
| `frecency_frecency_update.graphSearchEnabled` | AG-W | discovery change: graphSearchEnabled/queryPriorEnabled/graphSurfacesEnabled frecency switches |
| `frecency_frecency_update.queryPriorEnabled` | AG-W | discovery change: graphSearchEnabled/queryPriorEnabled/graphSurfacesEnabled frecency switches |
| `frecency_frecency_update.graphSurfacesEnabled` | AG-W | discovery change: graphSearchEnabled/queryPriorEnabled/graphSurfacesEnabled frecency switches |
| `frecency_backup_create.preset` | P3b | discovery change: backup v3 preset/includeHistory/includeWallpaper and replaceHistory |
| `frecency_backup_create.includeHistory` | P3b | discovery change: backup v3 preset/includeHistory/includeWallpaper and replaceHistory |
| `frecency_backup_create.includeWallpaper` | P3b | discovery change: backup v3 preset/includeHistory/includeWallpaper and replaceHistory |
| `frecency_backup_restore.replaceHistory` | P3b | discovery change: backup v3 preset/includeHistory/includeWallpaper and replaceHistory |
| `frecency_app_shortcuts.userSerial` | P2.2 | discovery change: userSerial on frecency_app_shortcuts/shortcut_launch/shortcut_pin |
| `frecency_shortcut_launch.userSerial` | P2.2 | discovery change: userSerial on frecency_app_shortcuts/shortcut_launch/shortcut_pin |
| `frecency_shortcut_pin.userSerial` | P2.2 | discovery change: userSerial on frecency_app_shortcuts/shortcut_launch/shortcut_pin |
| `frecency_widget_manage.topCount` | DW-1 | removed with the categories widget (DW-1); patching it fails closed with the migration message |
| `frecency_widget_manage.showSearch` | DW-1 | removed with the categories widget (DW-1); patching it fails closed with the migration message |

### Changed descriptions

| Tool | Unit | Discovery-change line |
|---|---|---|
| `frecency_snapshot` | PA3 | discovery change: descriptions of frecency_snapshot, frecency_accessibility_snapshot, frecency_sequence, frecency_find_act; compact element hintCut |
| `frecency_accessibility_snapshot` | PA3 | discovery change: descriptions of frecency_snapshot, frecency_accessibility_snapshot, frecency_sequence, frecency_find_act; compact element hintCut |
| `frecency_sequence` | PA5 | discovery change: descriptions of frecency_snapshot, frecency_accessibility_snapshot, frecency_sequence, frecency_find_act; compact element hintCut |
| `frecency_find_act` | PA4 | discovery change: descriptions of frecency_snapshot, frecency_accessibility_snapshot, frecency_sequence, frecency_find_act; compact element hintCut |
| `frecency_widget_get` | SURF-CFG/P4 | discovery change in gate report: widget get reports ranking/layoutMode/maxCount |
| `frecency_widget_manage` | SURF-CFG/P4 | discovery change in gate report: widget manage ranking/layoutMode/maxCount |
| `frecency_chrome_get` | SURF-CFG/P4 | discovery change in gate report: chrome get dockShowReasons/topSearchBar/notificationDots |
| `frecency_chrome_set` | SURF-CFG/P4 | discovery change in gate report: chrome set dockShowReasons/topSearchBar/notificationDots |
| `frecency_frecency_get` | SURF-CFG/AG-W | discovery change: frecency get reports newInstallBoostEnabled and AG-W switches |
| `frecency_frecency_update` | SURF-CFG/AG-W | discovery change: frecency update newInstallBoostEnabled and AG-W switches |
| `frecency_backup_create` | P3b | discovery change: backup v3 preset/includeHistory/includeWallpaper and replaceHistory |
| `frecency_backup_restore` | P3b | discovery change: backup v3 preset/includeHistory/includeWallpaper and replaceHistory |
| `frecency_app_shortcuts` | P2.2 | discovery change: userSerial on frecency_app_shortcuts/shortcut_launch/shortcut_pin |
| `frecency_tasker_run` | Tasker-fix | discovery change: descriptions of frecency_tasker_run, frecency_tasker_list |
| `frecency_tasker_list` | Tasker-fix | discovery change: descriptions of frecency_tasker_run, frecency_tasker_list |
| `frecency_config_get` | PL-2.5 | discovery change: descriptions of frecency_config_get, frecency_config_replace (launcher.appNames schema) |
| `frecency_config_replace` | PL-2.5 | discovery change: descriptions of frecency_config_get, frecency_config_replace (launcher.appNames schema) |
| `appearanceGet`/`appearanceSet` (scope=mode) | PL-3.3 | discovery change: descriptions gain iconSize/iconShape/themedIcons/labelLines |
| `frecency_appearance_get` | PL-1.9 | discovery change: appearance scope=mode cells (registry 351 to 353) |
| `frecency_appearance_set` | PL-1.9 | discovery change: appearance scope=mode cells (registry 351 to 353) |
| `frecency_appearance_get` | PL-4.2 | discovery change: appearance scope=drawer cell (registry 353 to 355) and description |
| `frecency_appearance_set` | PL-4.2 | discovery change: appearance scope=drawer cell (registry 353 to 355) and description |
| `frecency_config_get` | PL-4.2 | discovery change: description gains launcher.drawer schema |
| `frecency_config_replace` | PL-4.2 | discovery change: description gains launcher.drawer schema |
| `frecency_gestures_get` | PL-4.3/PL-9.3 | discovery change: description of frecency_gestures_get (swipe-up precedence table; action kinds notifications, quickSettings, recentApps, lockScreen, homeMenu) |
| `frecency_gestures_update` | PL-9.3 | discovery change: description of frecency_gestures_update names the five new action kinds |
| `frecency_appearance_set` | PL-9.4 | discovery change: description of frecency_appearance_set names background fit and dim |
| `frecency_appearance_get` / `frecency_appearance_set` | D29-12 | discovery change: descriptions name the six scope=drawer organization layout keys (free-form `document`; no input-schema property, cell or grant added) |
| `frecency_appearance_get` / `frecency_appearance_set` | D3 | discovery change: descriptions state scope=mode/drawer are explicit `command.appearance*` grant only, never bundle authority (O1=B; launcher.read.v5/v6 and launcher.edit.v6/v7 reach widgetDefault/background only) |
| `frecency_add_widget` | DW-1 | discovery change: frecency_add_widget widgetType enum drops categories and the addWidget widgetType=categories registry cell is removed (registry 355 to 354); placed copies migrate to grouped drawer browsing |
| `frecency_layout_apply` | DW-1 | discovery change: description of frecency_layout_apply widgetAdd drops categories |
| `frecency_categories_list` | DW-1 | discovery change: description of frecency_categories_list renders in grouped drawer browsing, not the removed categories widget |
| `frecency_widget_manage` | DW-1 | discovery change: description of frecency_widget_manage drops topCount/showSearch |
| `frecency_backup_preview` | DW-1 | discovery change: description of frecency_backup_preview reports migratedCategoriesWidgets |
| `frecency_backup_restore` | DW-1 | discovery change: description of frecency_backup_restore reports migratedCategoriesWidgets and the private archive |
| `frecency_config_replace` | DW-1 | discovery change: description of frecency_config_replace migrates a legacy categories widget and reports migratedCategoriesWidgets |
| `frecency_config_seed` | DW-1 | discovery change: description of frecency_config_seed migrates a legacy categories widget and reports migratedCategoriesWidgets |
| `frecency_category_suggest` | NS-4 | discovery change: description of frecency_category_suggest (evidenceTier, ordinal score/confidence, suggest-only, pinned/dismissed suppression) |
| `frecency_frecency_explain` | NS-5 | discovery change: description of frecency_frecency_explain (shadowEval pairedCandidates, flip-gate labelling) |
| `frecency_config_replace` | DW-3 | discovery change: description of frecency_config_replace launcher.drawer openKeyboard/showSuggestions defaults true to false |
| `frecency_category_suggest` | DW-7 | discovery change: description of frecency_category_suggest names the on-device classifier v2 sources, the seven evidenceTier values and dontLearn/archived exclusion |
| `frecency_shell` | D29-10 | discovery change: frecency_shell and command argument descriptions corrected from root-by-default to app sandbox by default and name the phone-only Root gate |
| `frecency_shell_stream` | D29-10 | discovery change: frecency_shell_stream and command argument descriptions corrected from root-by-default to app sandbox by default and name the phone-only Root gate |
| `frecency_frecency_explain` | D29-16 review | discovery change: description of frecency_frecency_explain names shadowEval coldStartPrior shadow totals (first 600 log events) |

## List B — answer-only (not a capture deviation)

| Answer field / ID | Unit |
|---|---|
| `compact answer compact` | PA3 |
| `compact answer unchanged` | PA3 |
| `compact answer foregroundPackage` | PA3 |
| `compact answer fingerprint` | PA3 |
| `compact answer window` | PA3 |
| `compact answer elements` | PA3 |
| `compact answer sensitiveOmitted` | PA3 |
| `compact answer sourceTruncated` | PA3 |
| `compact answer truncated` | PA3 |
| `compact answer omitted` | PA3 |
| `compact element id` | PA3 |
| `compact element role` | PA3 |
| `compact element semanticId` | PA3 |
| `compact element viewId` | PA3 |
| `compact element text` | PA3 |
| `compact element contentDescription` | PA3 |
| `compact element textCut` | PA3 |
| `compact element textHash` | PA3 |
| `compact element hint` | PA3 |
| `compact element hintCut` | PA3 |
| `compact element hasText` | PA3 |
| `frecency_sequence result checkpoints` | PA5 |
| `frecency_sequence result lastActionVerified` | PA5 |
| `settings:screen: IDs` | P3a |
| `settings:item: IDs` | P3a/F2 |
| `settings:gesture-action:<kind> IDs` | PL-9.3 |
| `settings:background-fit:<value> IDs` | PL-9.4 |
| `settings:background-dim:<percent> IDs` | PL-9.4 |
| `drag:target:remove` | P2.3 |
| `drag:target:uninstall` | P2.3 |
| `drag:target:app-info` | P2.3 |
| `widget:<id>:resize-frame` | P2.3 |
| `widget:<id>:resize-handle:<handle>` | P2.3 |
| `frecency_tasker_run result receivers` | Tasker-fix |
| `frecency_tasker_run error tasker_no_receiver` | Tasker-fix |
| `frecency_tasker_run lastRun outcome no_receiver` | Tasker-fix |
| `frecency_tasker_list result globalsSource` | Tasker-fix |
| `frecency_tasker_list result globalsOmitted` | Tasker-fix |
| `frecency_tasker_list result globalsError` | Tasker-fix |
| `frecency_tasker_list result globalsDetail` | Tasker-fix |
| `remote-tokens:sms-addresses` removed with the SMS field of the token form | PL-10 E6 C8 |
| `frecency_category_suggest result evidenceTier` | NS-4/DW-7 |
| `frecency_frecency_explain shadowEval pairedCandidates` | NS-5 |
| `frecency_frecency_explain shadowEval coldStartPrior` | D29-16 review |
| `frecency_backup_preview result migratedCategoriesWidgets` | DW-1 |
| `frecency_backup_restore result migratedCategoriesWidgets` | DW-1 |
| `frecency_config_replace result migratedCategoriesWidgets` | DW-1 |
| `frecency_config_seed result migratedCategoriesWidgets` | DW-1 |
| `frecency_launcher_catalogue result widgetTypes` | DW-1 |
| `frecency_appearance_get result organization` | D29-12 |
| `frecency_appearance_get result backBehavior` | D30-1 |

The D29-10 review applied the two D29-10 rows ahead of capture: only the `frecency_shell` and `frecency_shell_stream` sections of `docs/command-reference.md` (and the matching `docs/token-permissions.md` sections) were taken from a fresh generator run, so no document still calls root the default. D29-12 took only the description paragraphs of `frecency_appearance_get` and `frecency_appearance_set` (`appearanceGet`/`appearanceSet` in the permission reference); their schemas and cell tables stay as captured, so the `mode` and `drawer` scope rows are still pending. Every other row is still pending.

At capture: review the live diff against List A only. Any List A difference not listed here, and any listed List A difference absent from the capture, is a finding. List B appearing in answers is expected and must not be treated as a capture deviation.

### Timed window and self-disable (TIMED-PAIRING)

| Field | Unit | Discovery-change line |
|---|---|---|
| `frecency_remote_auth_enable.durationMinutes` | TIMED-PAIRING | timed window length on resume |
| `description:frecency_remote_auth_enable` | TIMED-PAIRING | description names durationMinutes auto-pause |
| `description:frecency_remote_auth_status` | TIMED-PAIRING | description names effective enabled and enabledUntil |
| `description:frecency_remote_tokens` | TIMED-PAIRING | description names action=selfDisable kill switch |
| `frecency_remote_auth_status result enabledUntil` | TIMED-PAIRING | answer-only; not a capture deviation |

Registry cell `remoteTokens(action=selfDisable)` (354 to 355 cells).
| `frecency_frecency_explain shadowEval lessInfluenced pairedCandidates` | C6 | answer-only; not a capture deviation: pairedCandidates gains lessInfluenced and influenced launch-source groups that partition the trials and sum to the totals |
| `frecency_frecency_explain shadowEval influenced pairedCandidates` | C6 | answer-only; not a capture deviation: pairedCandidates gains lessInfluenced and influenced launch-source groups that partition the trials and sum to the totals |

### Agent category proposals (C4)

| Field / description | Unit | Discovery-change line |
|---|---|---|
| `frecency_category_manage.proposals` | C4 | discovery change: frecency_category_manage action=propose with proposals [{component, reason}]; new registry cell categoryManage(action=propose), registry 355 to 356; new permission name command.categoryManage.action.propose; launcher.edit.v7 narrowed to propose-only for categories |
| `frecency_category_manage` | C4 | discovery change: description of frecency_category_manage names action=propose, owner Review suggestions apply, and launcher.edit.v7 propose-only narrowing |
| `frecency_category_suggest` | C4 | discovery change: description of frecency_category_suggest names propose-for-owner-review instead of direct assign for launcher.edit.v7 |
| `frecency_category_manage action=propose result proposed` | C4 | answer-only; not a capture deviation |
| `frecency_category_manage action=propose result skipped` | C4 | answer-only; not a capture deviation |
| `frecency_backup_restore result sourcePackage` | R3 | answer-only; not a capture deviation: restore result names the archive source package so the move checklist can tell a cross-package restore from a same-package one |
| `description:frecency_muse_open` | G9 | discovery change: description names the launcher.assistant choice for text and link sends, with chooser fallback when Muse is absent |
| `description:frecency_muse_status` | G9 | discovery change: description names assistantComponent and assistantMode from launcher.assistant |
| `frecency_muse_status result assistantComponent` | G9 | answer-only; not a capture deviation |
| `frecency_muse_status result assistantMode` | G9 | answer-only; not a capture deviation |
