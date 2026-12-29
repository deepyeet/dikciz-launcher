# Dikciz capabilities

The [developer manual](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/developer-manual.md) links complete [JavaScript](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/javascript-api.md) and [token permission](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/token-permissions.md) references. Command input schemas and ordinary type names come from installed discovery.

Use this catalog to choose the right feature. Use the running build's `controlStatus`, `automationStatus` and MCP tool schemas for exact command arguments, input limits, permissions and current availability. A declared Android permission does not imply an implemented action or a granted capability.

## Launcher and appearance

- Use a two-axis grid of native pages. Create, rename, reorder, select, remove, search and lock pages; select the Android Home destination. Each page has a fixed viewport and cell grid.
- Configure rows, columns, gaps and padding. Grid dimension changes shrink and reposition widgets, evict overflow items in saved order and report evicted identities. Removing a shortcut leaves its app installed. Explicit add, move and resize operations still refuse invalid placement.
- Search installed launchable apps by label or package. Launch them, add shortcuts, open Android app info, request uninstall, or force stop through the Shizuku bridge or, with the phone-only Root access gate on, root.
- Drop one shortcut onto another to make a native app folder. For remote creation, read installed component IDs from `appCatalogue`, then call `addWidget` with `widgetType: "appGroup"`, `components`, `title` and the target `pageId`. For main Home use `homeGet.pages.home.id`. Check the returned address and member count.
- Host real third-party Android AppWidgets, including their Android configuration flow.
- Create HTML widgets, install library packages, save complete documents as library templates, edit HTML/CSS/JavaScript/state, fit content within assigned cells, and change native widget appearance.
- Select themes, custom or system fonts, wallpapers and widget-style overrides. Locks prevent edits without blocking normal interaction.

Read the [user guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/user-guide.md) for native UI steps. Page and widget identities come from the current home, not from example names or guessed screen coordinates.

## Configuration and recovery

The public root is `/sdcard/Dikciz/`. `config.json` references separate page and widget documents. Complete widget-library templates, themes, fonts, wallpapers, control-port and remote-auth configuration, and logs have their own paths.

Valid home and rendering-asset edits are watched and applied without restarting the app. Valid listen-address and control-port edits automatically restart the affected listeners. Configuration replacement validates and saves atomically. Preserve unrelated root namespaces and avoid whole-document replacement for a narrow change. Read the [configuration guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/dikciz-configuration.md) before editing files or assembling a replacement.

Safe mode opens the bundled first page without overwriting saved configuration. Diagnostics, snapshots, logs, screenshots, UI dumps and recovery remain available, while normal home edits and device mutations are blocked. Reset restores bundled home and automation files, so obtain approval before using it.

## HTML bridge

HTML widgets receive `window.dikciz`, `window.selfWidget` and `dikciz-ready`. Start bridge work after that event.

| API | Capability |
| --- | --- |
| `dikciz.command(type, fields)` | Call a launcher command. |
| `dikciz.dispatch({ actions })` | Run typed actions and inspect each result. |
| `dikciz.emitEvent(name, payload, coalescingKey)` | Publish a custom event. |
| `dikciz.onEvent(listener)` | Subscribe while this widget renders; returns an unsubscribe function. |
| `dikciz.fitContent()` | Remeasure content-fitted height within its assigned cells. |
| `dikciz.pages()`, `dikciz.home()`, `dikciz.widget(address)` | Read the page map and saved records. |
| `dikciz.patchWidget(address, values)` | Persist supported HTML widget fields. Replacing source can destroy the calling WebView. |
| `dikciz.patchWidgetState(address, values)` | Persist another HTML widget's state. |
| `dikciz.patchDom(address, selector, values)` | Change rendered DOM without saving it. |
| `selfWidget.get()`, `selfWidget.patch(values)` | Read or patch this widget without hardcoding its address. |
| `selfWidget.patchState(values)`, `selfWidget.patchDom(selector, values)` | Change this widget's saved state or rendered DOM. |

Card instances use `selfWidget.itemFor(element)` or `selfWidget.item(id)` for independent state and files under the owning page/widget directory. Their methods include `getState`, `patchState`, `readFile` and `writeFile`. Removing a section's namespace marker and saved state removes its owned files; native Delete removes the whole WebView and all its instance files. Long press opens whole-widget controls, not a native per-section menu.

Browser events include `dikciz-ready`, `dikciz-state`, `dikciz-event`, `dikciz-item-state` and `dikciz-visibility`. Use `selfWidget.visible` to suspend polling when the WebView is hidden. HTML receives subscribed events only while its page is selected and its WebView exists. Durable event processing belongs in an external app or a remote client reading the event journal; there is no background script runtime (removed in 0.97.0). Read the [HTML bridge reference](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/scripting-tutorial.md#html-bridge-reference) for signatures and examples.

## Event sources

HTML widgets subscribe through `eventSubscriptions` and receive matching events only while rendered. Remote clients observe the same bus over WebSocket or replay it from the durable event journal.

Built-in event names: `time`, `alarm`, `battery`, `charging`, `powerSaveMode`, `deviceIdleMode`, `thermalStatus`, `screen`, `userPresent`, `nightMode`, `deviceConfiguration`, `packageChanged`, `ringerMode`, `interruptionFilter`, `connectivity`, `calendarEvent`, `contactsChanged`, `notificationPosted`, `notificationRemoved`, `accessibilityWindow`, `accessibilityServiceState`, the change-feed metadata events (`configChanged`, `appLaunched`, `agentCardPosted`, `agentCardAction`, `profileChanged`), and user-defined custom events.

Subscriptions support per-subscriber delivery intervals and optional coalescing keys. Alarm subscriptions require `alarmIntervalMilliseconds`; notification subscriptions can filter packages. Content fields never reach placed widgets, only metadata. Read [every built-in event](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/scripting-tutorial.md#every-built-in-event) before writing an automation.

## Typed actions

These actions are available through the documented HTML/network action executor. Android access checks still apply.

| Action | Capability |
| --- | --- |
| `selectPage` | Select a page. |
| `patchWidget`, `patchState`, `patchDom` | Change saved widget fields/state or rendered HTML. |
| `launchApp`, `appAction` | Open a component or run supported app actions. |
| `postNotification`, `sendSms` | Post a notification or send an SMS with Android approval and access. |
| `explicitIntent` | Dispatch an explicit activity or broadcast intent. |
| `emitEvent` | Publish a custom event. |
| `mediaControl`, `setMediaVolume` | Control an allowed media session or set integer `levelPercent` (0..100). |
| `notificationControl` | Invoke a supported notification action token. |
| `lockDevice` | Lock the screen with enabled Device Administration. |
| `accessibilityAction`, `accessibilityGesture`, `accessibilityGlobalAction` | Act on another app's fresh accessibility state or use supported system navigation actions. Gestures (`tap`, `hold`, `doubleTap`, `swipe`, `twoFingerSwipe`) are humanized by default; `humanize: false` sends the exact gesture. |

Read [all action fields](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/typed-actions.md) for fields, allowed targets and outcomes. SMS can cost money. Notification actions, intents and cross-app interactions can affect other apps; keep them within the user's requested task.

## Remote controls and UI automation

MCP also exposes packaged documentation through `resources/list` and `resources/read`. Start with `dikciz://docs/index`, then fetch the needed guides or recipes individually. Discovery returns eight entries per page; follow `nextCursor`. Each section is at most 4096 UTF-8 bytes. The supplied client supports `mcp-resources` and `mcp-read <uri>`. Read the [resource guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/mcp-resources.md) for the protocol and examples.

WebSocket, Streamable HTTP MCP and plain HTTP expose the same launcher command target:

- Discover protocol, command fields, matching tools, limits, automation access, policy vocabulary, sensors and event schemas.
- Identify the serving package and version with `deviceInfo`, inspect installed packages with `packageInfo`, and restart with `restart`. Reconnect and verify a new `application.instanceId`; do not kill the process through its own shell.
- Use `launcherHandoff` to transfer control between installed Dikciz release and debug packages. Verify target package and version after reconnecting. Each target needs file access; same-package handoff changes nothing.
- Capture the actual visible Android display with `displayScreenshot` on Android 11+ with owner-enabled Accessibility. Existing `screenshot` captures the launcher window.
- Inspect semantic UI snapshots, find or wait for nodes, obtain home/widget/config records, logs, diagnostics, screenshots and UI dumps.
- Tap, long press, select pages, scroll, set text, launch apps, place/move/resize widgets and configure the page grid.
- Read app catalogue and execute supported app actions.
- Replace or seed complete configuration, or reset the home after approval.
- Dispatch typed actions, synchronize automation services and open Android access setup.
- Use `autoRequestPermissions: true` on commands to request owner review when Android access is missing. Default calls return permission status without prompting. Use `requestDeviceAccess` or `dikciz_request_device_access` with one `requirementId` to ask directly. Read the returned permission state, `notificationPosted` and `instructions`, tell the owner to check the phone, then verify access before explicitly retrying an authorized operation.
- Inspect another app through Accessibility and invoke supported node actions. Obtain a fresh snapshot; its ID expires after five seconds and changed windows invalidate it.
- Browse, read, upload and create files or directories anywhere Android grants Dikciz access. Transfer binary files in bounded chunks.
- Run device shell commands and explicit Android intents. `shell` runs in the app sandbox by default (`root: false`); `root: true` or `backend: "root"` requires the owner's phone-only Root access gate (Frecency Settings, Root access) and an approved `su`. Shell defaults are 30000 milliseconds and 65536 output bytes; set `timeoutMilliseconds` and `maxOutputBytes` per call and inspect the live schemas for supported ranges.
- Stream live shell output, including logcat, with `shellStream` or `dikciz_shell_stream`. A zero timeout keeps streaming until stopped or disconnected. Use the supplied client for automatic MCP SSE log opt-in and `--stream-raw` for output bytes. Stop only an owned stream with `shellStreamStop` or `dikciz_shell_stream_stop`. Read the [streaming guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/files-and-apks.md#stream-logs-and-long-running-commands).
- Inspect remote bearer-auth state and enable or disable it after approval. Password creation, replacement and clearing are phone-side operations.
- Subscribe to the persistent WebSocket event schema advertised by `controlStatus`, including command completion, UI rendering, HTML-widget events and automation events.
- Deliberately crash one HTML renderer to test recovery through `htmlWidgetRendererCrash`. This is a diagnostic, not a normal widget operation.

For exact commands and MCP tools, read [automation control](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/automation-control.md) and query the live contract. Do not manufacture a remote command by copying an action name. Match WebSocket replies by request ID while handling interleaved events. For MCP, use modern stateless discovery or the negotiated legacy initialization/session flow advertised by the server.

## Bridges

Owner-enabled bridges (Termux, Tasker, Muse, share routing,
typed intents) are documented in the packaged guide
frecency://docs/guides/bridges and docs/bridges.md; read that
before using them. Tasker: taskerRun can fail
tasker_no_receiver when no receiver exists for the fixed
ACTION_TASK broadcast (market package included), and
taskerList reports globalsSource=varlist|unavailable for
global variable names.

## Access, logs and verification

Android owns runtime permissions, special access, roles and root approval. Notification listening, Do Not Disturb control, Accessibility, Health Connect, exact alarms, battery exemptions, file access and Device Administration have separate setup requirements. Use `automationStatus` and the phone's Automation access screen to distinguish unsupported, unavailable and not-yet-granted access. A broad manifest declaration is not permission to grant everything.

Daily UTC JSON Lines files at `/sdcard/Dikciz/logs/YYYY-MM-DD.log` cover HTML console warnings/errors and launcher components. **Settings**, **Configure logging** selects the minimum level and retention; defaults are INFO and seven days. The logging object also configures the 16 MiB cleanup budget. The viewer and remote log tools expose bounded safe records, including app targets as nullable `componentPackage` and their `actionType`. Successful app launches stay logged without a popup. Read the [logging reference](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/dikciz-configuration.md#logs) for filtering, retention and redaction.

For app and activity launches, inspect every `activityLaunches` record. Only `verified: true` with `outcome: "launched"` proves the target was observed in the foreground; acceptance, missing Accessibility and timeouts do not. Native launches write the same terminal observation to logs. Verify requested work through the fresh UI or read-back configuration, each action's outcome and the automation history. State patches persist; DOM patches do not. A queued event, successful transport response or missing error is not proof the intended Android effect occurred.

## Activity and backup

Use activityRead for persistent command metadata and resourceUsage for measured CPU/network plus widgets. resourceControl pauses a selected resource; cancellation never rolls back completed work. See [operations](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/operations.md).

Use backupCreate, backupsList, backupPreview and backupRestore for encrypted home snapshots. Restore needs previewId, exact sha256 and confirm=true; automation remains disabled by default. Authentication and listener settings are excluded. See [backups](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/backups.md).
