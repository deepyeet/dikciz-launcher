---
title: "Remote control"
description: "Connect HTTP, WebSocket and MCP clients, set listener addresses, authenticate, inspect UI, dispatch events and recover missing permissions."
permalink: /automation-control/
nav_order: 4
has_children: true
---

# Frecency automation control

Frecency exposes WebSocket, Streamable HTTP MCP and plain HTTP commands through two listeners. They call the same launcher command target.

Ordinary MCP, WebSocket, HTTP, HTML and enabled Lua command calls share validation, execution and Android permission recovery. Network calls also enforce bearer authentication and browser Origin rules. Enabling a Lua script grants owner command access independently of its returned-action policy. See the [Lua command reference](scripting-tutorial.md#return-device-and-launcher-actions-from-lua). Live `shellStream` and `shellStreamStop` use network transports only; HTML and Lua have no stream delivery channel.

| Interface | Device listener | Lab host listener after `make dikciz-run` |
| --- | --- | --- |
| WebSocket | `ws://127.0.0.1:19001/v1/automation` | `ws://127.0.0.1:19101/v1/automation` |
| Streamable HTTP MCP | `http://127.0.0.1:19002/mcp` | `http://127.0.0.1:19102/mcp` |
| HTTP JSON commands | `http://127.0.0.1:19002/v1/automation` | `http://127.0.0.1:19102/v1/automation` |

Both listeners default to device loopback. Set their listen address and ports through `control/ports.json` or Settings as described in [Control ports](dikciz-configuration.md#control-ports). Use ADB forwarding with loopback binding, or configure a network address for direct private-network access without USB. `make forward` creates generic host-loopback forwards on `19001` and `19002`. `make dikciz-run` owns its separate `19101` and `19102` forwards.

## Automation history and instruction authoring

Open **Frecency > Automation debugger** for retained SQLite execution history, causal traces and intercepted Lua/JavaScript simulation. `automationHistory`, `automationHistoryEvent` and `automationSimulate` share the executor across MCP, HTTP, WebSocket and script bindings. History semantic row IDs use persistent record IDs, so a refresh does not redirect a tap to a different record. See the [debugger guide](automation-debugger.md) for scope, retention, payload access and simulation limits.

Open **Frecency > Skills, agents & rules** to manage owner instructions. `assistantLibrary` lists, reads or inspects the library; `assistantLibraryValidate` checks a draft; `assistantLibraryManage` performs revision-checked changes. Built-in authoring guides load on demand. Instruction semantic IDs derive from their paths and remain stable when content or enabled state changes. Read-only discovery hides management and the executor rejects forced writes. See [assistant authoring](assistant-library.md#author-through-the-shared-api).

## Assistant

The assistant button opens the Muse app (`com.facebook.aura`); there is no built-in chat. `assistantLibrary`, MCP `dikciz_assistant_library`, lists skill/agent/rule metadata or reads a relative file under `/sdcard/Dikciz/assistant/` for external agents. It shares the executor across ordinary bindings and requires the corresponding read grant for remote tokens. See [skills, agents and rules](assistant-library.md).

## Companion workflows

The [GPS todo example](todo-app-tutorial.md) demonstrates the same customAppEvent/state calls and native geofence events through a complete editable app.

[Custom apps](custom-apps.md) expose list/read/install/control/event/state/schedule/alert/runtime through this same executor. Their full UI/backend bundles and app-local state are public files. Full owner authority or the corresponding explicit operation grants are required; read-only agents see only list/read/runtime and cannot invoke or mutate an app. `snapshot.screen: "customApp"` includes the app ID, native manager controls and editor fields. Generic urgent modals use `customAppAlert` and `app:<id>:warning:*` semantic nodes; SOS retains its existing IDs below.

[Safety, journeys and devices](companion.md) adds typed commands through the same executor and all ordinary bindings, including HTML and Lua. Read the installed schemas and targeted permission recovery before performing effects.

An attached SOS countdown appears as `snapshot.screen: "sosWarning"`, with stable `sos:warning:backdrop`, `sos:warning:title`, `sos:warning:countdown`, `sos:warning:details` and `sos:warning:cancel` nodes. Existing snapshot, screenshot, tap and scroll commands operate on the actual warning view. `sosStatus.warning` reports its presentation and speech state; inspect [SOS warning behavior and Android limits](safety-and-journeys.md#audible-cancellation-warning) before claiming the owner saw or heard it.

## Offline search

`searchQuery`, `searchRead`, `searchCollections` and `searchIndex` expose the shared persistent SQLite index. Search the protected documentation and installed-tool collections, or explicitly index owner data in separate collections. MCP uses the corresponding `dikciz_search_*` tools. HTML, Lua and JavaScript use the same execution and read-only checks. See [search, ranking, aliases and limits](search.md).

## Direct Android data

Use [native device control](native-device-control.md) for contacts, tracked SMS, calendars, call history, SIMs, clipboard, location, notifications, media sessions and device state. Commands call Android APIs through the shared target. Start with `nativeDataStatus` for resources and grants. MCP resources `dikciz://docs/guides/native-data` and `dikciz://docs/recipes/contact-sms` cover discovery and the SMS workflow.

## Connect without USB

An embedded tailnet node (tsnet, default off) can replace the
phone-Tailscale-app plus ingress-proxy path: Frecency joins the tailnet
as its own tagged node and serves both planes over tailnet TLS. See
[Embedded tailnet node](tsnet-embedded-node.md). The setup below remains
the fallback until that node is proven on device.

A signed release APK includes both interfaces. Direct access needs Python on the controlling computer or a native Streamable HTTP MCP client, a reachable private network, and the phone's own Android access grants. It does not need Android Lab, an emulator, ADB, root or a USB cable.

### Set up the phone

1. Install Frecency, select it as Home, and grant shared-storage access so it can read `/sdcard/Dikciz/`.
2. If using Tailscale, connect both devices to the tailnet. Check its access policy for traffic **from the computer running the client to the phone**, on TCP ports `19001` and `19002` or your configured replacements. An allowed connection in the reverse direction is insufficient.
3. In Frecency, open **Settings**, **Automation**, **Configure remote bearer authentication**. Set a password and enable authentication before choosing a network binding.
4. Open **Configure control ports**. Set **Listen address** to `0.0.0.0`, keep distinct WebSocket and MCP ports, and save. Alternatively, save this complete record at `/sdcard/Dikciz/control/ports.json`:

```json
{
  "version": 1,
  "listenAddress": "0.0.0.0",
  "websocketPort": 19001,
  "mcpPort": 19002
}
```

`0.0.0.0` binds all IPv4 interfaces, including Wi-Fi and a reachable VPN interface. It is not the address to enter in a client. A numeric address assigned to one local interface also works; it must exist when the listener binds. IPv6 bindings use numeric addresses such as `::1` or `::`. Existing files without `listenAddress` keep device loopback. The [configuration reference](dikciz-configuration.md#control-ports) defines validation and fallback behavior.

Endpoint changes restart both listeners automatically, close current connections and invalidate MCP sessions. This also works while another Android app is in front. Reconnect and repeat protocol initialization at the new endpoint. Saving identical endpoints leaves existing connections open.

### Connect from the controlling computer

Replace `phone.example` below with the phone's reachable private hostname or IP. For Tailscale, use the phone's name shown in your tailnet or its Tailscale IP. Run the client on the computer your access policy allows. A build server or another SSH host can have different access rules even when it sees the same online phone.

The Python client reads `DIKCIZ_REMOTE_BEARER_TOKEN` from its environment. Load the password from your secret store or ignored environment file. In an interactive Bash terminal, this prompts without echoing it or putting it in shell history:

```bash
read -r -s -p 'Frecency bearer password: ' DIKCIZ_REMOTE_BEARER_TOKEN
printf '\n'
export DIKCIZ_REMOTE_BEARER_TOKEN
python3 scripts/dikciz-control.py websocket controlStatus --host phone.example --port 19001 --pretty
python3 scripts/dikciz-control.py mcp-tools --host phone.example --port 19002 --pretty
python3 scripts/dikciz-control.py mcp dikciz_snapshot --host phone.example --port 19002 --pretty
```

Run from a checkout so the client's companion Python modules are available. It uses the Python standard library and handles protocol negotiation itself. Successful discovery should report `listenAddress: "0.0.0.0"` and the configured ports. The MCP snapshot should return the current launcher screen.

Configure a native MCP client with transport **Streamable HTTP**, URL `http://phone.example:19002/mcp`, and an `Authorization: Bearer <password-or-token>` header through that client's secret configuration. The WebSocket endpoint is `ws://phone.example:19001/v1/automation`. Use the phone's device ports, not the `19101` and `19102` host ports used by the lab's ADB forwards.

The endpoints do not provide TLS themselves. An encrypted VPN protects traffic over its tunnel; a direct Wi-Fi connection needs a trusted network. A wildcard bind also makes the ports available to reachable Wi-Fi clients. Bearer authentication and network access rules remain separate controls.

### Diagnose a failed connection

| Symptom | Check |
| --- | --- |
| Hostname fails, IP works | Name resolution on the computer running the client. Use the phone's reachable private IP while fixing DNS. |
| TCP connection times out | The phone's binding, client-to-phone access policy, routes and filtering. A Tailscale tunnel ping alone does not prove application reachability. |
| Connection refused | Frecency is running, both ports are correct, and no other app owns a selected port. Read the listener status and logs on the phone. |
| `401 Unauthorized` | Authentication is enabled and the client has the current bearer password. Network reachability is already working. |
| `403 Forbidden` from a browser | Browser Origin restrictions apply on network bindings too. Use a native client rather than weakening those checks. |
| `GET /mcp` returns `405` | Expected. Use a valid modern or legacy MCP POST; `mcp-tools` checks the connection. |
| MCP tools connect but an action is denied | Check `automationStatus`, the relevant Android permission or special access, and any automation policy required for the action. |

From the controlling computer, `nc -vz phone.example 19001` and `nc -vz phone.example 19002` test TCP reachability when netcat is installed. If debugging through an authorized ADB connection, `adb -s "$SERIAL" shell 'nc -n -z -w 3 127.0.0.1 19001'` checks the listener internally. Repeat for port `19002`, and use the phone's interface IP to distinguish a loopback-only binding. Internal success does not prove another device can connect.

If direct access is unwanted, keep `127.0.0.1` and use [ADB forwarding](https://github.com/psyb0t/dikciz-launcher/blob/main/.agents/skills/dikciz-launcher/references/setup.md#forward-the-control-ports). Deleting `control/ports.json` or choosing **Reset to defaults** restores loopback and the default device ports.

## Files, APKs and CLI results

All three APIs support `fileList`, `fileRead`, `fileWrite`, `fileMkdir`, `apkInstall`, `apkInstallStatus` and `shell`. MCP exposes their corresponding `dikciz_file_*`, `dikciz_apk_*` and `dikciz_shell` tools. File commands accept absolute paths anywhere Android permits Frecency access. Use bounded binary chunks for transfers and poll the Android installer session for its final outcome.

Live command output uses `shellStream` and `shellStreamStop`, with `dikciz_shell_stream` and `dikciz_shell_stream_stop` on MCP. WebSocket pushes correlated events; MCP and HTTP use SSE. Read [streaming commands](files-and-apks.md#stream-logs-and-long-running-commands) for logcat, cancellation, timeouts and client examples.

Plain HTTP accepts POST JSON command envelopes at `/v1/automation` on the MCP listener, with the same bearer and Origin checks. It requires no MCP session and returns the WebSocket result/error envelope. The client supports `http`, `upload` and `download` commands. Read the [file, APK and shell reference](files-and-apks.md) for schemas, limits, examples and installation states.

## Who can connect

The default device-loopback binding accepts local software. An explicitly configured network address also accepts clients that can reach that interface and port. For example, `0.0.0.0` listens on every IPv4 interface. Tailscale access depends on the controlling computer being allowed to reach the phone and the chosen TCP ports in the tailnet access policy. Rules can allow phone-to-computer traffic while denying computer-to-phone traffic.

- Web pages: browsers send an `Origin` header that page scripts cannot change. Both planes refuse every origin except `http(s)://127.0.0.1` and `http(s)://localhost` on any port. A WebSocket upgrade from another origin, including the opaque `null` origin, gets `403 Forbidden`. A page served from a permitted loopback origin can connect; a page served from an external origin cannot.
- Native clients: the Frecency client, clients reaching a configured network interface or ADB forward, Termux scripts and other apps send no `Origin` and are accepted.
- Installed apps: any app on the phone can open a socket to `127.0.0.1`. While the bearer password is off, that app can run every command Frecency offers with Frecency's permissions, including shell commands, intents, SMS and Accessibility input. Turn the bearer password on if you install apps you do not trust.

## Discover the current build

Use the live contract instead of copying command names into a client:

```bash
python3 scripts/dikciz-control.py websocket controlStatus --port 19101 --pretty
python3 scripts/dikciz-control.py websocket automationStatus --port 19101 --pretty
python3 scripts/dikciz-control.py mcp-tools --port 19102 --pretty
```

`controlStatus.transports` reports `websocket`, `mcp` and `http` endpoints with their current `listenAddress`, `port` and `path`. HTTP shares the MCP listener. File edits restart the affected listeners automatically. The file watcher handles changes as they arrive. Its fallback scan runs every five seconds while Home is started and every ten seconds while Home is stopped. `controlStatus` lists the protocol version, commands, fields, matching MCP tools, input limits, safe-mode state, and persistent event schema. `automationStatus` lists current Android access, policy vocabulary, event subscription fields, and available sensors. Treat these responses as the source of truth for a running build.

The `automationStatus.deviceAccess` inventory contains ordinary SMS runtime permissions, without a default SMS role or a `role` kind.

The supplied client is dependency-free:

```bash
python3 scripts/dikciz-control.py websocket snapshot --port 19101 --pretty
python3 scripts/dikciz-control.py mcp dikciz_script_logs --port 19102 --pretty
python3 scripts/dikciz-control.py events --port 19101 --count 10
```

`--arguments` accepts JSON or `@path/to/file.json`. The `events` command emits one WebSocket event per JSON line.

## Log levels and app-action records

The public `logging` object controls the minimum level and retention. Native **Settings**, **Configure logging** edits the same values and applies them immediately. Defaults are `info` and seven days. Valid levels are `debug`, `info`, `warn` and `error`; retention is 1 through 90 days. DEBUG includes every emitted severity. Logs rotate by UTC day beneath `/sdcard/Dikciz/logs/`. Writes are asynchronous through a bounded single-writer queue per log directory (ordering preserved; debug/info drop first under overflow, warn/error evict them), with `fd.sync()` batched at 250 ms or on warn/error. Log-tail, script-log and diagnostics reads flush the queue first, and crash capture flushes with a bounded wait, so readers never miss already-logged records.

`scriptLogs` and `dikciz_script_logs` expose recent bounded records. Each record includes nullable `componentPackage` for an app target and `actionType` for its action. `app_action_completed` with `outcome: "launch_requested"` records acceptance only. The later `activity_launch_observed` record carries the terminal outcome and target package; `launched` means a visible target window was observed. The native viewer shows this metadata too. Older records without a package remain readable with `componentPackage: null`. Successful launches do not generate UI popups; failures still provide visible feedback. Secret redaction applies even at DEBUG.

## Bearer authentication

Remote access starts open for deliberate local forwarding. On the phone, open **Settings**, then **Automation**, then **Configure remote bearer authentication** to set a password. The phone can replace it without the old password. Revoke any access tokens before clearing or disabling authentication. The public record stores a bcrypt verifier and enabled state at `/sdcard/Dikciz/control/remote-auth.json`, never the plaintext password.

Create named credentials with per-token grants through **Manage access tokens**. See [remote access tokens](remote-access-tokens.md) for grant selection, native management, API arguments, revocation and discovery filtering. Local owner bindings keep their direct owner access; read-only actors are restricted independently.

When enabled, WebSocket upgrades and HTTP/MCP requests need:

```text
Authorization: Bearer <password-or-token>
```

The client reads the value from `DIKCIZ_REMOTE_BEARER_TOKEN` by default. The remote-auth commands inspect, enable and disable the requirement; they cannot retrieve, replace or clear the password. File commands protect the verifier, while independent shell authority has separate limits; see [credential boundaries](android-access.md#credentials-and-privilege-limits). Enabling or disabling it requires an owner credential even while the requirement is disabled. Revoke every token before disabling authentication. An invalid auth record refuses connections; repair or clear it from the phone.

## WebSocket

Start each connection with `hello`:

```json
{
  "requestId": "00000000-0000-4000-8000-000000000001",
  "type": "hello",
  "protocolVersion": 1
}
```

Each later request has a UUID `requestId` and a `type`. Replies carry that same ID. Clients must match by ID instead of receive order. A successful reply has `type: "result"`. A rejected request has `type: "error"`, a finite `code`, and a message.

| Group | WebSocket commands | MCP form |
| --- | --- | --- |
| Discover | `controlStatus`, `automationStatus` | `dikciz_control_status`, `dikciz_automation_status`. |
| Read | `snapshot`, `find`, `waitFor`, `homeGet`, `widgetGet`, `configGet`, `scriptLogs`, `diagnostics`, `screenshot`, `uiDump`, `remoteAuthStatus` | Matching tool listed by `controlStatus`. |
| Configuration | `configReplace`, `configSeed`, `reset` | `dikciz_config_replace`, `dikciz_config_seed`, `dikciz_config_reset`. |
| Semantic UI | `tap`, `longPress`, `selectPage`, `scrollBy`, `scrollTo`, `setText`, `launchApp` | Matching tool listed by `controlStatus`. |
| Placement | `addWidget`, `widgetMove`, `widgetResize` | `dikciz_add_widget`, `dikciz_widget_move`, `dikciz_widget_resize`. |
| Page grid | `gridSet` | `dikciz_grid_set`. |
| Chrome | `chromeGet`, `chromeSet` | `dikciz_chrome_get`, `dikciz_chrome_set`. |
| Launcher apps | `appCatalogue`, `appAction` | `dikciz_app_catalogue`, `dikciz_app_action`. |
| Automation | `automationTrigger`, `automationDispatch`, `automationServiceSync`, `openAutomationSetup` | Matching tool listed by `controlStatus`. |
| Renderer diagnostic | `htmlWidgetRendererCrash` | `dikciz_html_widget_renderer_crash`. |
| Cross-app Android UI | `accessibilitySnapshot`, `accessibilityAction` | `dikciz_accessibility_snapshot`, `dikciz_accessibility_action`. |
| Device | `shell`, `shellStream`, `shellStreamStop`, `intent` | `dikciz_shell`, `dikciz_shell_stream`, `dikciz_shell_stream_stop`, `dikciz_intent`. |
| Device inspection | `deviceInfo`, `packageInfo` | `dikciz_device_info`, `dikciz_package_info`. |
| Launcher recovery | `restart`, `launcherHandoff` | `dikciz_restart`, `dikciz_launcher_handoff`. |
| Listener keepalive | `listenerKeepaliveGet`, `listenerKeepaliveSet` | `dikciz_listener_keepalive_get`, `dikciz_listener_keepalive_set`. |
| Visible Android display | `displayScreenshot` | `dikciz_display_screenshot`. |
| Bearer setting | `remoteAuthEnable`, `remoteAuthDisable` | Matching tool listed by `controlStatus`. |

`configReplace` and `configSeed` require one complete assembled `config` object. They validate and save atomically. `reset` restores the bundled home and bundled automation files.

`tap`, `longPress`, and `launchApp` require `semanticId`. `selectPage` needs `pageId`. `addWidget` needs `widgetType`. `widgetMove` and `widgetResize` need `widgetAddress` and `cell`. `gridSet` needs `columns`, `rows`, `gapDp`, and `outerPaddingDp`. `setText` needs `semanticId` and `text`. `automationTrigger` needs `scriptId`. `automationDispatch` needs `sourceWidgetAddress` and `actions`. Read `controlStatus` for all current field and range rules.

`selectPage` confirms the visible page selection. Its durable manifest write runs afterward on the configuration worker, through the same procedure for native input, HTTP, WebSocket and MCP. A later selection supersedes queued older selections. A storage failure appears in the launcher logs and UI, then the launcher reloads the stored selection. The immediate response does not confirm a disk flush.

`appCatalogue` lists the launchable Android apps with their semantic IDs, human labels, package names, and flattened components, plus the supported app actions. It also reports `usageAvailable`, `usageReason` and `usageWindowDays: 7`. With Android Usage access, each app has `foregroundMilliseconds` over that window; otherwise it is null. Foreground time is `DATA_READ.usage`, separate from the widget/custom-allowed `DATA_READ.appInventory`: HTML widgets and custom apps are denied `sort:"foreground"`, and any actor without usage authority (including appInventory-only scripts) receives null `foregroundMilliseconds` with `usageAvailable:false` and `usageReason:"usage_not_granted_for_actor"` even in a label-sorted catalogue. The catalogue retains label ordering; clients with usage authority can rank by foreground time. Reading the catalogue never requests Usage access automatically. Its optional `query` filters case-insensitively on label and package name. `appAction` needs `action` and a flattened `component`. The actions are `launch`, `addShortcut`, `appInfo`, `uninstall`, and `forceStop`. `addShortcut` places an app shortcut tile in the first free grid cell of the selected page, and reports `page_full` when the page has no free cell. `uninstall` and `appInfo` hand off to Android, which runs its own confirmation. `forceStop` needs root and reports `root_unavailable` when `su` is missing or denied. Frecency never falls back to the app shell for it. Lua action records have no selected-page context, so they must not send `appAction` with `addShortcut`.

Every external activity launch uses one task-isolated launcher, including drawer and shortcut taps, `launchApp`, `appAction`, activity intents, Lua and HTML. Commands that start activities return an `activityLaunches` array. Each record contains `launchId`, `component`, `expectedPackageName`, nullable `observedPackageName`, `accepted`, `verified`, `outcome`, nullable `reason` and `durationMilliseconds`. WebSocket, MCP, HTTP and HTML command replies wait off the Android UI thread for the same observation. `accepted: true` means the Android launch call returned without throwing. It does not prove Android displayed or allowed the target.

A `launched` outcome and `verified: true` require the target package to remain the active visible Accessibility window for at least 300 milliseconds, observed within five seconds of the request. `appAction` uses that terminal outcome for launches, and reports `app_info_opened` only after observing Android Settings; `launchApp.launched` is true only after verification. A target that never appears returns `launch_not_observed`, with `reason: "target_not_foreground"`. A locked phone returns `device_locked`. Missing Accessibility, unresolved targets, interrupted observation and observation-worker timeouts return `launch_unverified` with an explicit reason. `launch_not_observed` means no stable target window was observed within the deadline; it does not prove that the target can never open. No missing observation becomes success, no permission is silently granted, and no failed observation automatically retries the launch. Verification describes the observation interval; an app can still close or crash afterward.

Native taps use the same observer asynchronously and log the terminal `activity_launch_observed` record with a unique `launch_id`. Lua and direct typed activity actions return the same terminal outcome vocabulary. Broadcast dispatch remains an acceptance result because it does not open an activity. Android-owned result flows, including widget binding, keep their own result callbacks.


Group app tiles on the device by dropping one onto another. To create a populated group in one call, look up exact component strings with `appCatalogue` and pass them to `addWidget` with `widgetType: "appGroup"`. A whole layout import through `configReplace` can also include groups.

The native app drawer uses this same catalogue and action runtime. Open it with **All Android apps**, through launcher controls, by swiping up from the dock/recents row, or by swiping up from the bottom 140 dp of Home; opening focuses search and raises the keyboard. Search is fzf-style fuzzy subsequence matching over app labels and package names with smart case (lowercase query case-insensitive, uppercase case-sensitive), ranked by fuzzy score, then pins, then frecency; `appCatalogue` query filtering and ranking use the same matcher. Tap a row to launch its app. Open its overflow or long press the row for the other app actions.

`openAutomationSetup` opens native Automation settings. Its **Set up full device access** button opens the separate **Full device access** task, which the owner can return to through Recents after switching apps or reviewing an Android panel. The checklist refreshes from actual grants on resume.

While that screen is resumed, `snapshot.screen` is `deviceAccess`. Semantic snapshots, `find`, `tap`, `scrollBy`, `scrollTo`, UI dumps and launcher screenshots use its views through WebSocket, MCP and HTTP. Stable controls are `settings:device-access:next`, `settings:device-access:close`, `settings:device-access:progress` and `settings:device-access:scroll`. Each requirement has a `settings:device-access:entry:<requirementId>` label; missing requirements also have a `settings:device-access:setup:<requirementId>` button. Closing or leaving setup removes its controls from the current semantic target. Targeted remote permission reviews continue to request only their selected capability.

`shell` uses `/system/bin/sh -c` when `root: false`. When `root` is absent or true, Frecency first checks `su -c id -u`. Only exactly `0` allows the requested command to run and report `executionScope: "root"`. A missing, denied, malformed, or timed-out probe returns WebSocket error `root_unavailable` or an MCP tool error. Frecency never relabels or falls back to the app shell. Optional `timeoutMilliseconds` and `maxOutputBytes` set the command timeout and captured output budget. Defaults are 30000 milliseconds and 65536 bytes. MCP schemas and `controlStatus.limits` advertise their ranges and defaults. The [shell reference](files-and-apks.md#execute-android-cli-commands) includes examples and client wait behavior. Successful results include `executionScope`, `exitCode`, `output`, and `outputTruncated`. `intent` supports `activity` and `broadcast`. Android decides whether the requested component can run.

`automationTrigger` queues one `manual` event for an enabled script with an enabled manual subscription. Acceptance means the event was queued. Read script status and logs to see whether its actions completed.

`htmlWidgetRendererCrash` and `dikciz_html_widget_renderer_crash` take a rendered HTML `widgetAddress`. They call Android WebView's documented renderer crash URL for that widget so a developer can verify renderer-loss recovery. The immediate result is `crash_requested`. Read `scriptLogs` or `dikciz_script_logs` for `html_widget_renderer_gone` followed by `html_widget_renderer_recovered`. Android can place several WebViews in one renderer process, so it can report loss for more than one widget. Frecency recreates each reported widget in place. It does not rebuild the selected page or write configuration.

Read [remote device operations](remote-device-control.md) for build identification, acknowledged restart, listener recovery, full-display screenshots and Android privilege boundaries. `restart` writes its reply before recreating the launcher and listeners. Reconnect and verify a changed `deviceInfo.application.instanceId`; do not kill the process through its own shell.

## MCP protocol modes

Connect a Streamable HTTP client to `/mcp`. Modern protocol 2026-07-28 supports stateless server/discover, tool and resource requests with per-request metadata and mirrored HTTP method/name headers. Legacy clients negotiate an initialized session with protocol 2025-11-25, 2025-06-18 or 2025-03-26; their calls do not require modern metadata. The supplied client manages its own connection. See the [complete protocol contract](mcp-protocol.md).

JSON is the ordinary response format. Shell streaming returns SSE for that tool call. GET returns 405; WebSocket provides persistent launcher events. Authentication, Origin validation, schemas and Android access apply in both MCP modes.

## Cross-app Android UI

Enable **Frecency cross-app automation** in Android's Accessibility settings before requesting a cross-app tree. The Automation access sheet opens that system panel. Frecency can report the missing access and open the panel, but Android requires the phone owner to turn the service on. Neither a WebSocket or MCP client nor a Lua or HTML widget can enable it.

`accessibilitySnapshot` and `dikciz_accessibility_snapshot` return the active Android window as one bounded document:

```json
{
  "snapshotId": "opaque-id",
  "packageName": "com.example.app",
  "windowId": 12,
  "nodeCount": 4,
  "truncated": false,
  "nodes": []
}
```

Each node has a generated path ID such as `node.2.1`, nullable `text`, `contentDescription`, `viewIdResourceName`, finite supported `actions`, state, and screen bounds. A child that contains a visible label can have no action of its own. Walk its generated parent path to find the enclosing clickable row. The snapshot contains at most 256 nodes, descends at most 16 levels, and bounds copied text fields to 512 characters. Frecency retains at most 32 live snapshot descriptors. The next snapshot request returns `accessibility_snapshot_limit` until a five-second descriptor expires.

`accessibilityAction` and `dikciz_accessibility_action` use `snapshotId`, `nodeId` and an action from the node's `actions` list. `setText` requires `text`, up to 8,192 characters. Use `copy` for the target app's current selection and `paste` to insert the current Android clipboard at the target app's selection or caret. Both require a visible, enabled, focused node that advertises the action. Password fields are excluded. Copy and Paste take no `text` field and return no clipboard payload. Scope tokens with `command.accessibilityAction.action.copy` or `command.accessibilityAction.action.paste`. The legacy `ui.control` grant alone leaves these actions unavailable. The snapshot ID lasts five seconds. Before acting, Frecency resolves the current root and node again. It rejects expired or changed windows, including a visible update elsewhere in the captured tree, instead of trusting a retained Android node. An expired descriptor returns `accessibility_snapshot_expired`; a descriptor that still exists but no longer matches its active window returns `accessibility_snapshot_stale`. An accepted action reports `executed`; Android can still return `android_rejected`. If the Accessibility service is unavailable, `accessibility_not_enabled` takes precedence over a retained descriptor's expiry. That result tells an unattended script to report the access problem instead of a stale local snapshot.

A rejected action from an enabled automation script writes the normal action and script-failure records to `/sdcard/Dikciz/logs/`. WebSocket `scriptLogs` and MCP `dikciz_script_logs` return the same bounded projection. When `logging.notifyOnScriptError` is enabled and Android allows notifications, the existing per-script quiet period also applies to rejected actions. A direct WebSocket or MCP action returns its exact synchronous error without creating a background script-error notification.

The focused `make dikciz-test-accessibility-third-party` target installs a separate local Android fixture and proves both remote transports act on its visible native button. It also proves that an update anywhere in the captured fixture tree invalidates an earlier descriptor before another action can report success. A physical-phone run can prove owner-state parity after a clean current install, but direct cross-app actions remain unavailable until the owner enables Accessibility in Android settings.

Send a screen gesture with `automationDispatch` over HTTP or WebSocket, or with `dikciz_automation_dispatch` over MCP. Use an existing HTML `sourceWidgetAddress`. Each typed `accessibilityGesture` uses a current `snapshotId` and a `gesture` from the table below. Coordinates are integer screen pixels within the current display. Use a fresh snapshot for each gesture that changes the screen.

| Gesture | Additional fields | Input Android receives |
| --- | --- | --- |
| `tap` | `x`, `y` | One short touch near the point. |
| `hold` | `x`, `y` | One long touch near the point. The target app and Android settings decide when to treat it as a long press. |
| `doubleTap` | `x`, `y` | Two touches close together, inside Android's double-tap window. |
| `swipe` | `startX`, `startY`, `endX`, `endY` | One touch path from the start to the end. Choose a short duration for a flick or a longer duration for a slow drag. |
| `twoFingerSwipe` | `startX`, `startY`, `endX`, `endY`, `secondStartX`, `secondStartY`, `secondEndX`, `secondEndY` | Two paths at once. Move them together for a pinch or apart for a spread. At least one finger must move, and the two starting and ending positions must be distinct. |

Every gesture also takes these optional fields:

| Field | Default | Meaning |
| --- | --- | --- |
| `durationMilliseconds` | See meaning | Integer, 1 through 10,000 ms. For `tap`, `hold` and `doubleTap` it is the press time of each touch, and a `doubleTap` allows 1 through 100 ms. For swipes it is the whole path. A humanized gesture varies a given duration by about 12 percent. Without it, a humanized tap or double-tap press draws its own time, a hold lasts about 650 ms and a swipe or two-finger swipe about 520 ms, each varied the same way. |
| `humanize` | `true` | `false` sends the exact gesture: a stationary press on the point for the full duration, straight lines at constant speed, and a fixed 60 ms gap between the two touches of a `doubleTap`. `durationMilliseconds` then defaults to 100 ms for a tap, 650 ms for a hold, 60 ms per double-tap press, 520 ms for a swipe and 520 ms for a two-finger swipe. |
| `targetWidth`, `targetHeight` | None | `tap`, `hold` and `doubleTap` only. The touched element's size in pixels, for example from a snapshot node's `bounds`. With both set, a humanized touch lands inside the element. Without them, it lands within about 2 mm of the point. |

A humanized gesture follows measurements of real people instead of replaying exact numbers. The figures come from the [Touchalytics](https://www.mariofrank.net/touchalytics/) raw touch data, fitted by [`scripts/fit-dikciz-touch-model.py`](https://github.com/psyb0t/dikciz-launcher/blob/main/scripts/fit-dikciz-touch-model.py):

- A tap presses for about 90 ms. Most fall between 40 and 280 ms, and none reach 400 ms, where Android starts a long press. It lands scattered around the point and slightly below the centre of its target, and rolls under a millimetre in about a third of presses. A hold always rolls slightly, as a resting finger does.
- The two touches of a `doubleTap` land near each other, about 110 ms apart. Touchalytics has no double taps, so this gap is chosen to sit inside Android's double-tap window rather than fitted.
- A swipe bows sideways by about 5 percent of its length, with a small tremor. Its speed rises and falls a few times, peaks about a third of the way through, and is usually still above zero when the finger lands and when it lifts. It ends within about a millimetre of the requested end.
- The second finger of a `twoFingerSwipe` goes down up to 30 ms after the first.

Planned points that would fall off the display are kept on its edge. Each launcher process draws its own touch habits once, so its gestures vary around one consistent hand rather than the whole population. Android still marks every gesture as injected by an accessibility service and reports a fixed pressure and contact size, so humanizing does not hide that the input came from automation. A receiving app that checks those signals will still see it.

The result reports `humanized` and the planned `durationMilliseconds`. Frecency rechecks the active window just before dispatch. `executed` reports Android's completion callback. Inspect the destination app to verify effects such as scrolling or zoom. Android can cancel an in-flight gesture when another touch takes over. Other outcomes include `gesture_cancelled`, `gesture_timeout`, `android_rejected` and `accessibility_gesture_invalid`. Set a client timeout above the gesture duration, especially when using the full 10 seconds or batching actions.

The touch-check fixture in [`tests/configurable-widget-provider`](https://github.com/psyb0t/dikciz-launcher/tree/main/tests/configurable-widget-provider) logs every touch it receives as a `DikcizTouchTrace` line. [`scripts/score-dikciz-touch.py`](https://github.com/psyb0t/dikciz-launcher/blob/main/scripts/score-dikciz-touch.py) reads those lines and reports the scripted-input signs it finds: ruler-straight or constant-speed swipes, taps on one pixel or on a target's exact centre, repeated durations, and one double-tap gap repeated exactly. The focused live test sends the same session with `humanize: false`, which the scorer must flag, and again humanized, which it must pass.

For example, POST the following body to the plain HTTP endpoint at `/v1/automation` after taking an `accessibilitySnapshot`. Substitute a unique request UUID, an existing widget address and the returned snapshot ID.

```json
{
  "requestId": "00000000-0000-4000-8000-000000000001",
  "type": "automationDispatch",
  "sourceWidgetAddress": "1H1V-example",
  "actions": [
    {
      "type": "accessibilityGesture",
      "snapshotId": "snapshot-from-accessibilitySnapshot",
      "gesture": "hold",
      "x": 300,
      "y": 600,
      "targetWidth": 240,
      "targetHeight": 120,
      "durationMilliseconds": 800
    }
  ]
}
```

`accessibilityGlobalAction` takes one `action`: `back`, `home`, `recents`, `notifications`, `quickSettings`, `lockScreen`, or `takeScreenshot`. Android decides whether a particular global action is currently available. Frecency returns its actual result. Accessibility does not provide arbitrary hardware key injection.

The commands return exact errors for disabled access, unavailable windows, unknown, expired, stale, or over-limit snapshots, missing nodes, unsupported actions, and invalid text. `automationStatus.androidAccess.accessibility` and the `deviceAccess` record show the actual owner-controlled state. The two transports return the same status document.

The Accessibility service publishes `accessibilityWindow` into the automation event bus. Its bounded payload contains `packageName`, `className`, `eventType`, and `windowId`. It also publishes `accessibilityServiceState` with a fixed `state` of `connected`, `interrupted`, or `disconnected`, plus the current `enabled` Boolean. A policy needs the `accessibility` capability to subscribe to either event. Lifecycle events do not contain an Android window snapshot.

Event delivery is demand-tiered so an enabled service with no consumer costs nothing. The service starts idle, requesting no event types from Android; on-demand snapshot, gesture and screenshot commands do not need the event stream. A deliverable remote WebSocket client, a journal long-poll wait (`eventJournalRead`/`eventConsumerRead` with `waitMilliseconds`) that could return `accessibilityWindow`, or an activated app state machine with an `accessibilityWindow` transition arms the transitions tier: window-state and windows-changed events only (`eventType` 32 and 4194304). Window-content-changed events (`eventType` 2048) are published only while an explicit local subscription that would actually receive them exists — an enabled, activated script with the `accessibility` capability, HTML widget or custom app subscribed to `accessibilityWindow`, or an activated state machine whose transition match names `eventType` 2048 — coalesced to at most one per window per effective interval (the fastest local subscriber's `minimumIntervalMilliseconds`, floored at one second), latest event trailing. A window transition cancels pending coalesced content for that window. With the phone-only accessibility gate closed the service is always idle and publishes nothing. Remote clients and journal waits therefore observe transitions, not content churn; subscribe locally to receive content changes. `automationStatus.accessibilityDemand` (also in the diagnostics bundle) reports the current tier, demand counts by source, coalescing interval, last tier change and received/coalesced/published/dropped event counters.

Lua receives `context.androidAccess` on every event. It is a read-only copy of the `automationStatus.androidAccess` map, so a script can report an owner-controlled missing capability before it tries an action. During an `accessibilityWindow` event, Lua also receives the bounded active-window document as `context.accessibility`. It contains `snapshotId` and `nodes`, not a retained Android object. Return an action in the normal event result:

```lua
return {
  actions = {
    {
      type = "accessibilityAction",
      snapshotId = context.accessibility.snapshotId,
      nodeId = "node.2",
      action = "click"
    }
  }
}
```

Lua can return the same gesture and global-action records. For a coordinate tap, derive integer coordinates from a visible node's `bounds` in the copied snapshot. HTML does the same through `dikciz.dispatch({ actions: [...] })`:

```javascript
const snapshot = await dikciz.command("accessibilitySnapshot");
await dikciz.dispatch({
    actions: [{
        type: "accessibilityGesture",
        snapshotId: snapshot.snapshotId,
        gesture: "tap",
        x: 200,
        y: 400,
        durationMilliseconds: 100,
    }],
});
```

An HTML widget first calls `await dikciz.command("accessibilitySnapshot")`, then sends the same action record through `dikciz.dispatch({ actions: [...] })`. HTML and network dispatch share the JSON action parser; Lua returned actions have their own table parser. Both feed the same live node re-resolution, action runtime, outcome log and Android access checks. The [typed action reference](typed-actions.md) documents field and policy differences. A stale or invalid direct action returns its exact accessibility outcome in the action result. It does not retain a node or click a replacement control.

## Events and semantic UI

Persistent WebSocket events include `automation_command_completed`, `automation_ui_rendered`, `html_widget_event`, and `automation_event`. `automation_ui_rendered` reports the selected page after an immediate native page selection. `automation_event.fields.event` is the same copied automation event document that scripts and HTML widgets receive: `type`, `source`, `timestampMilliseconds`, `coalescingKey`, and `payload`. Frecency continues publishing it while its native Activity is behind another Android screen, as long as the control plane remains running. MCP has no persistent launcher-event subscription. Its shell tool can stream SSE; ordinary event-journal commands provide bounded cursor replay and long polling through every binding. Use `automationStatus`, configuration and script-log tools to verify consumers. `controlStatus` describes current event fields.

Read a fresh `snapshot` after any native screen change. Dialog, picker, provider-child, resize, and page-menu semantic IDs can disappear immediately.

Tap `launcher:android-apps` to open the Android app drawer. The Frecency bundle manager uses `launcher:controls:apps` inside the launcher controls. Select the displayed source with `widget:<id>:editor:file` in the HTML widget editor or `lua-script:file` in the script editor. Full device access exposes `settings:device-access:skip` while a next step remains.

`longPress` on `page:navigation:horizontal:edge:before`, `:edge:after`, or the matching `page:navigation:vertical:` IDs creates one saved, selected, empty page at that rail's far end. There is no provisional page and no cancel control to tap afterwards. The page menu carries `page:menu:<pageId>:move-left`, `:move-right`, `:move-up`, and `:move-down`. Each reports `enabled` false when no page exists at the neighbouring coordinate, and tapping a disabled one writes nothing. A successful reorder logs `page_moved` with `page_direction`, `page_column`, and `page_row`; a refused one logs `page_move_rejected`.

The bottom chrome includes launcher controls and page search. `launcher:controls` opens the Frecency menu. Its `launcher:controls:apps` button opens the native Frecency apps manager directly; Android applications remain in the separate app drawer. `launcher:page-search` opens the page jump list, which exposes `launcher:page-search:query` for `setText`, one `launcher:page-search:page:<pageId>` button per match, and `launcher:page-search:empty` when nothing matches. A query matches a case-insensitive substring of either the page title or its `1H1V` address, and an empty query lists every page. Tapping an entry performs the same selection as `selectPage`. Opening the sheet logs `page_search_opened` with `page_count`. Frecency never logs the query text or the page titles.

A snapshot contains a stable `semanticId`, role, enabled and checked state, clickability, visibility, bounds, text, content description, and an Android resource ID where one exists. Use semantic IDs for automation. Do not derive coordinate taps from text. Provider child IDs include an opaque render token and expire after provider updates, page changes, and removals.

A snapshot also reports the page grid. `grid` carries `columns`, `rows`, `gapDp`, and `outerPaddingDp`. Every entry in `widgetReferences` carries its logical `cell` with `column`, `row`, `columnSpan`, and `rowSpan`, plus the rendered screen `bounds` when that widget is on the selected page, or null when it is not. Only the cell is persistent; the bounds are render-time values.

`homeGet` returns pages keyed by page ID, one-based page address such as `1H2V`, and the `home` alias. Each page contains widgets by simple ID and full address. That is also the map exposed to HTML widgets.

The current page snapshot includes `scroll.y`, `scroll.extent`, and `scroll.range`. They report the actual native page scroll position and bounds, not a simulated value. `scrollBy` accepts integral `deltaY`. `scrollTo` accepts a current semantic ID. For a control inside a native dialog or nested ScrollView, it scrolls that containing view and returns its actual `y`, `range` and `extent`. Semantic `tap` focuses editable fields and requests the keyboard. These procedures are shared by HTTP, WebSocket and MCP.

A native page is one fixed viewport and does not grow, so on a normal home `scroll.range` equals `scroll.extent` and both commands are no-ops. Scrolling belongs to an HTML widget's own document or to an Android provider that owns its scrolling, never to native placement.

## Placement commands

`addWidget` creates one top-level item and selects its page. Pass `widgetType` as `html`, `appGroup`, or `scriptDashboard`. Optional `pageId` targets a specific page. Omit it to use the current page. The command uses the first fitting free cells, reading left to right and then down. Use `widgetMove` and `widgetResize` for specific placement. A missing or locked page returns `page_not_found` or `page_locked` without inserting a widget.

For `appGroup`, supply `components` as an ordered array of 1 to 32 unique Android component strings and an optional `title`. Each component string must fit in 512 characters. Omitting the title uses the default group label. `components` applies only to app groups; `title` also applies to `html`. The result includes the saved `components`, `memberCount`, `address` and `cell`. Existing widgets keep their cells. To target main Home even when viewing another page, take `pageId` from `homeGet` at `pages.home.id`.

For `html`, `packageId` optionally instantiates a widget-library template from `launcherCatalogue`: source, height mode and default span come from the template, and `title` overrides the template title. An unknown package returns `widget_package_unavailable` without inserting.

App shortcuts keep the existing `appAction` route with `addShortcut`. Android provider widgets use `providerCatalogue` plus `providerManage` (below) because Android owns their binding step.

## Page and widget management

`pageManage` (MCP `dikciz_page_manage`) manages page structure with an `action`: `create` (optional reference `pageId`, default the selected page; optional `title`, `axis` horizontal/vertical, `side` before/after; the new empty page is selected), `delete` (`pageId` plus `confirm:true`; refuses the last page with `last_page`, a locked page with `page_locked`, or a page containing a locked widget with `widget_locked`; widgets on the page are deleted with it and provider allocations are released), `rename` (`pageId`, `title`), `move` (`pageId`, `direction` left/right/up/down, swapping positions with the neighbouring page; a locked neighbour also refuses), `lock` (`pageId`, `locked`) and `setHome` (`pageId`). Locked pages refuse rename, move and delete. The result carries the page record with `address`, `position`, `locked`, `widgetCount`, home/selected state and page counts. Page moves change widget addresses; rediscover them with `homeGet`.

`widgetManage` (MCP `dikciz_widget_manage`) manages one widget by `widgetAddress`. Action `delete` needs `confirm:true` and releases a provider widget's appWidgetId through the normal cleanup. Action `patch` changes at least one of `title`, `enabled`, `locked`, `style` (a configuration style object, or `null` to clear the override), `component` and `displayStyle` (app widgets only: retarget and iconLabel/button/buttonIconLabel), `components` (app groups only: 1 to 32 unique components in display order), and `showTitle` (HTML widgets only: the native title label above the widget, default `false`, reported in the enriched widget document so it round-trips through `widgetGet` and patch). Fields invalid for the widget type are rejected with `validation_failed`; a title patch also renames provider widgets. Action `saveToLibrary` (HTML widgets only) saves the widget as the template named by `packageId`; replacing an existing package needs `confirm:true`. A locked page or widget refuses delete and patch, except a patch whose only field is `locked:false`. The patch result is the enriched widget document (also returned by `widgetGet` and `addWidget`) with `pageId`, `locked`, `style` and the type-specific fields.

`launcherCatalogue` (MCP `dikciz_launcher_catalogue`) is the read-only discovery surface for structure edits: widget-library template packages (`packageId`, title, description, `defaultSpan`, `heightMode`; source is not included), addable widget types, themes with the selected theme and its clean/modified/missing state, bundled/system/local font IDs and files, wallpaper files, and page/widget/title limits. `themeApply` (MCP `dikciz_theme_apply`) applies a catalogue `themeId` exactly like the native theme picker — launcher background, style defaults and per-widget style overrides are cleared — except overrides on locked pages and locked widgets are preserved and counted in `preservedStyleOverrides`. An unknown theme returns `theme_not_found`.

`providerCatalogue` (MCP `dikciz_provider_catalogue`) lists installed Android app-widget providers with provider component, package, label, description, minimum and target-cell sizes, and configurable/reconfigurable flags, paged with `offset`/`limit` and an optional `query`. `providerManage` (MCP `dikciz_provider_manage`) action `add` takes a catalogue `provider`, optional `pageId` and `title`, and runs the same pending flow as the native picker: the result `state` is `added`, `bind_approval_pending` (Android bind approval is open on the phone) or `configuration_pending` (the provider's configuration activity is open). Only one provider add may be pending (`provider_add_pending`). Verify with `homeGet`/`widgetGet` before claiming the widget exists. Action `reconfigure` takes the `widgetAddress` of a provider widget with a configuration activity and opens it on the phone, reporting `configuration_pending`; locked pages/widgets refuse.

These management commands are sensitive: HTML widgets and custom apps are denied them outright, and automation scripts need the `commandLauncher` policy grant. Token access is through the `launcher.read`/`launcher.edit` bundles or explicit `command.<type>` grants; see [token permissions](token-permissions.md). All of them are blocked in safe mode.

## Configuration validation, safe mode and restart

`configValidate` (MCP `dikciz_config_validate`) dry-runs the strict configuration parse and validation used by `configReplace` without saving, rendering or activating anything. It returns `valid` with page/widget/script counts, or a `configuration_invalid` error carrying the parser message. It works in safe mode and while storage access blocks the saved configuration, so an assembled document can be checked before it is submitted.

`restart` accepts `safeMode`. Entering safe mode (`safeMode:true`) requires the explicit `launcher.safeMode` grant; a plain restart, including leaving safe mode, requires explicit `command.restart`. Neither is part of `launcher.edit`. In safe mode, `configReplace` and `configSeed` are save-only recovery: the document is validated and atomically written and the result state is `saved_pending_restart`, but nothing from it is rendered, synced or executed until a normal restart. Page, widget, theme and provider management stays blocked in safe mode.

`widgetMove` and `widgetResize` take a `widgetAddress` and an explicit `cell` with `column`, `row`, `columnSpan`, and `rowSpan`. A chosen rectangle is accepted or rejected, never silently relocated.

```bash
python3 scripts/dikciz-control.py websocket addWidget \
  --arguments '{"widgetType":"scriptDashboard"}' --port 19101 --pretty
python3 scripts/dikciz-control.py websocket widgetMove \
  --arguments '{"widgetAddress":"1H1V-device-card","cell":{"column":2,"row":0,"columnSpan":2,"rowSpan":1}}' \
  --port 19101 --pretty
```

All three return the widget document, including its saved `cell`. A rejection returns one of the finite placement failures, writes nothing to the public tree, and emits one bounded diagnostic:

| Code | Meaning |
| --- | --- |
| `page_full` | The page has no free cell for any further item. |
| `grid_collision` | The requested cells are already used. |
| `grid_bounds` | The rectangle leaves the configured grid. |

`controlStatus` publishes the same finite list as `placementFailures`. The WebSocket error envelope carries the value in `code`. The matching MCP tools `dikciz_add_widget`, `dikciz_widget_move`, and `dikciz_widget_resize` return `isError` with the same value in `structuredContent.code`, so both planes report one taxonomy.

## Capabilities, state, config diff, undo and presence (0.41.0)

Twelve foundations commands are classified in the registry and reachable only through explicit `command.*` grants — no bundle gained them and none is a baseline tool. `capabilities` answers from a per-actor field allowlist (scoped callers never see transports, bridges, audit counters or other actors). `stateSnapshot`/`stateDiff` are actor-bound with capture-time and read-time grant filtering and capped diffs. Configuration documents carry canonical-JSON structural and full revisions (`configRevision`/`configFullRevision` on `configGet` and save results); `configDiff` matches pages, widgets and scripts by stable ID with source redacted to hashes by default. Every structural save is journal-first; `undoList`/`undoPreview`/`undoApply` expose the journal with mandatory CAS on apply and privilege-rollback gating. `activityRead` joins audit digest, `authorizedBy` and hash-chain fields, with denial coalescing and `verifyChain`; `activityConfigure` is owner-only. `presenceGet` is an on-demand in-hand heuristic with confidence, `wake` is rate-limited, and `keepAwake` leases are bounded, notified and actor-filtered. Script grants for undo and config diff are dedicated buckets (`commandUndo`, `commandConfigDiff`): holding `commandConfig` alone no longer reaches the undo journal or retained pre-image diffs. Scoped undo applies only to the caller's own entry when the current structural revision still equals that entry's after-revision and the rollback touches no hard privilege (scripts, automation, limits, logging, version, unknown namespaces); home/chrome/page/widget rollbacks are soft privilege and follow the same non-diverged rule. `configDiff` `fromRevision` pre-images are actor-visible only. See [operations](operations.md#capabilities-state-undo-and-presence) and HARDENING.md.

## Verified actions, layout batches, change feed, intent catalogue and agent cards (0.42.0, hardened 0.42.1-0.42.2)

Seven T2 commands (249 tools, no new Android permissions, merged total stays 21), all denied to HTML widgets/custom apps and in safe mode, each with a registry cell and script bucket grant. `verifiedAction` runs one allowlisted inner command through the full pipeline under the originating actor (N1; shell/SDK/config-replace/token-admin/jobs/nested verified excluded, `intent` owner-only), then polls a postcondition and reports `verified`, `unverified` (coarse/unavailable source, never proof), `timeout` with last observed state, or `action_failed`. Input injection (`tap`, `longPress`, `setText`, `scrollBy`, `scrollTo`, `accessibilityAction`, `accessibilityGesture`, `accessibilityGlobalAction`) is presence-gated on every path (command, script, `automationDispatch`, verified inner): denied while the keyguard is locked or the phone is in hand with high confidence; owner-UI taps are exempt. Agent-card actions additionally require a real owner touch — semantic tap, verifiedAction, accessibility action/gesture and owner-token paths are refused for card controls, and card titles/action IDs are redacted in semantic snapshots except for the owner and the card's own actor, while accessibility trees and screenshots (which render every actor's cards together, with no per-card attribution) redact/mask all cards for every non-owner, agent-cards grant or not; a non-owner reads its own cards through the semantic snapshot and `agentCardsList`. Card bounds for screenshot masking and gesture gating publish from the container's layout-change listener, before the frame they describe draws. `layoutApply` applies up to 64 layout operations as one atomic save with mandatory `expectedConfigRevision` CAS, dry-run diff, strict whole-result validation and one undo entry; each operation is re-checked as its existing single command, and provider-widget add is excluded because owner bind approval is not atomic. The change feed journals `configChanged`, `packageChanged`, `appLaunched`, `agentCardPosted` and `agentCardAction` always, metadata only; known content fields and location coordinates are stripped recursively before journaling. Grant epochs: legacy `events.read`/explicit journal grants/script `commandAudit` never receive the T2 feed types live or in the journal; `events.read.v2`/script `commandChangeFeed` alone is restricted to the journal-always metadata set through actor-namespaced named consumers; both epochs together read the full journal. Scripts need the dedicated `commandLayoutApply` bucket for `layoutApply` (`commandLauncher` alone gains nothing), plus per-operation grants. `intentCatalogue` is read-only exported-activity/deep-link/shortcut discovery (`apps.read.v2` superset; `apps.read` unchanged) and grants no launch authority. Agent cards (`agentCardPost`/`agentCardsList`/`agentCardManage`/`agentCardsPolicy`, `agentCards.post` bundle, policy set owner-only) are structured plain-text home cards with allowlisted actions, priority, quiet hours, mandatory expiry, dedupe and per-actor anti-spam limits; approval decisions are recorded and published on the change feed, never executed by the card. New bundles are new IDs (`launcher.edit.v3`, `apps.read.v2`, `events.read.v2`, `agentCards.post`); existing holders gain nothing. See dikciz://docs/guides/agent-cards.

## Frecency, usage analytics and hide list (0.43.0, hardened 0.43.1/0.43.2)

Four T3 commands (253 tools, no new Android permissions, merged total stays 21), denied to HTML widgets/custom apps. `frecencyGet` returns the effective `launcher.frecency` model (weights, half-life, window, pins, boosts, exclusions, hidden) plus `usageAvailable` and per-signal availability. `frecencyUpdate {patch}` applies a validated partial patch (weights merge per key, lists replace), journals undo, flags referenced-but-uninstalled packages in `unknownPackages`, and carries the downgrade warning. `frecencyExplain {query?, offset, limit, includeHidden?}` returns the ranked per-app breakdown (score, decayed launches, days since last used, foreground minutes, search selections, notifications, component scores, pin/excluded/hidden flags); hidden apps are excluded unless `includeHidden` is authorized. `usageAnalytics {windowDays?, compareWindowDays?, unusedSinceDays?, offset, limit, includeHidden?}` returns aggregate launches, foreground minutes, active days, last-used, first-install time and trend deltas versus the previous window; one row per package, totals cover caller-visible packages before the `unusedSinceDays` filter, non-owner callers get day-coarsened `lastUsedAt` and `firstInstallTime` (exact timestamps are owner-only), unused last-used is known over `max(windowDays, unusedSinceDays)` with `unusedSinceDays` capped at 365, the lookback bound, and launch day-buckets attribute by event time at window boundaries, and no raw usage events leave the device on any path. `appCatalogue` gains `sort: "frecency"` (pins first, excluded removed, `frecencyScore` per entry, model window governs) and `includeHidden`; query ranking puts text-match tier before pins/frecency. Explain ranks eligible apps first and excluded apps last, flagged; non-owner explain/catalogue scores round to two decimals and explain days-since/foreground are whole units. The frecency dock renders pins even without usage access and otherwise requires a positive score; drawer search re-ranks when async scores land and pins rank without usage.

Grants (G1): `launcher.read.v3` adds `frecencyGet`, `launcher.edit.v4` adds `frecencyGet`/`frecencyUpdate`, `apps.read.v3` adds `frecencyExplain`/`usageAnalytics` plus the catalogue frecency sort and `includeHidden`. Existing bundles and sort-specific explicit grants gain none of these; scoped schemas remove the frecency enum value and `includeHidden`, and scoped results strip `frecencyScore`/`hidden`/`hiddenCount` and hidden explain/analytics rows. Hidden authority is ONE predicate (`maySeeHidden`) used by handlers, remote policy, schema/result filters and every snapshot/screenshot surface: owner, `apps.read.v3`, `launcher.read.v3`, `launcher.edit.v4`, explicit `command.frecencyGet`, the all-operations `command.appCatalogue` grant (documented exception: its scope is all accepted catalogue arguments), or explicit `command.configGet`. The configGet inclusion is a documented decision: `configGet` returns the full document, `launcher.frecency` included, because stripping it would make a get/replace round-trip silently delete the model — a config reader already holds the hide list. Scripts: `commandFrecency` covers the model/hide list and `includeHidden` variants, `commandConfig` likewise, and the breakdown/analytics/frecency-sort additionally require the dedicated `commandFrecencyRead` bucket; pre-existing `commandDataRead.usage` scripts gain none of the T3 reads. `frecencyGet` works in safe mode; update/explain/analytics and the catalogue frecency/hidden variants are blocked there.

Hidden apps are presentation-hidden, not access-controlled: explicit component launch and placed widgets still work. For actors without hidden authority, semantic snapshot nodes naming a hidden app redact ID and label to `launcher:hiddenApp:redacted`, accessibility text redacts including descendants, launcher/display/stream screenshots mask the pixels including custom-title placed widgets (resolved from configuration, not rendered text) and the whole of any hidden-referencing dialog (the active dialog's bounds and hidden flag are published; an app-actions or destructive-confirm dialog for a hidden app masks and gates as a unit, generic Uninstall/Confirm buttons included), find reports not-found, and semantic tap/long-press/set-text, accessibility action/snapshot and gesture inside such a dialog or on a hidden node or bound is denied/redacted. Mutation results follow the same rule: `widgetManage` delete echoes a null title and `providerManage` a null provider component for hidden placed widgets. `widgetGet`/`homeGet` redact placed hidden titles/components/providers and group member counts, `providerCatalogue` and `notificationsList` filter hidden packages, group dialogs and the group editor omit hidden members, and `intentCatalogue` and state-snapshot apps/notifications/foreground sections filter hidden packages, including re-filtering stored snapshots on read — aggregate snapshot counts null out on that re-filter when a hide list applies, because truncated per-package detail cannot subtract a hidden package exactly (fresh capture counts stay numeric). A failed hidden-list load fails closed to the last-known list. Model and bounds are defined in [configuration](dikciz-configuration.md#frecency-model-and-hide-list).

## Gestures, search providers, profiles, context modes and DND (0.44.0, hardened 0.44.1)

Fourteen T4 commands (267 tools), denied to HTML widgets/custom apps. Reads (`gesturesGet`, `searchProvidersGet`, `profilesList`, `contextModesGet`, `dndGet`) work in safe mode; mutations, search query/execute and `dndSet` are blocked there (`profileSwitch`/`contextModeActivate` dryRun cells are read-only and safe-mode allowed, docs and registry aligned in 0.44.1). All config mutations accept optional `expectedConfigRevision` CAS, journal one undo entry, and carry a downgrade warning; older builds preserve the `launcher.gestures`/`launcher.searchProviders`/`launcher.profiles`/`launcher.contextModes` namespaces verbatim and ignore them.

Gestures: `gesturesGet` returns effective mappings (context-mode override over profile override over base) plus the base; `gesturesUpdate {patch:{mappings}}` maps `swipeUp`, `swipeDown`, `swipeLeft`, `swipeRight`, `doubleTapEmpty`, `longPressEmpty`, `twoFingerSwipeUp`, `twoFingerSwipeDown` to `none`, `openDrawer` (default swipe-up), `openSearch`, `selectPage`, `switchProfile`, `launchApp`, `toggleDnd`, `runScript` or `activateContextMode`. Precedence: no gesture over keyguard, drawer, dialog, safe mode or widget editing; canvas swipes page (horizontal = column, vertical = row) whenever a neighbour exists; swipe-up opens the drawer only from the dock/recents row, the bottom-edge zone, or the drawer button, never mid-canvas; agent cards and chrome own their touches except a bottom-edge swipe-up on the bottom chrome row; widgets own theirs except the bottom-zone swipe-up; double-tap/long-press require empty space; `edgeOnly` mappings (default) yield to paging and fire only where paging cannot, `edgeOnly: false` takes the swipe over from paging. `runScript` fires only for enabled, manual-subscription scripts that are activation-pinned at fire time. `toggleDnd` likewise fires only when the exact mapping (base, profile or mode source) was pinned by a DND-authorized save — owner, explicit `command.dndSet`, or a `commandDnd` script/rule; introducing or changing a `toggleDnd` mapping through `gesturesUpdate`/`profilesUpdate`/`contextModesUpdate`/`configReplace` without that authority is denied, and a mapping planted via config file or backup restore is inert until re-saved with DND authority. Preserving an identical mapping while editing something else is not new authoring. Every gesture action is also reachable without the gesture: drawer/search buttons, page indicators, app tiles, and the profile/mode/DND commands.

Search providers: `searchProvidersGet`/`searchProvidersUpdate` manage the ordered registry (`apps`, `settings`, `actions`, `web` enabled by default; `contacts`, `files` disabled). Privacy per provider is reported (`localOnly`, `localOnlySensitive`, `queryLeavesDeviceOnExecute`); the web query leaves the device only on execute/tap. Custom actions, file roots and the web template are private state (`filesDir/control/search-providers.json`), never in the public config document; bundle holders see counts/redaction, custom actions are always title/alias projections. Writing that private state needs the owner, explicit `command.searchProvidersUpdate` plus `command.searchProviderExecute`, or both the update and execute script buckets — `launcher.edit.v5` edits provider enable/order only. Custom actions are a closed allowlist (0.44.1): `VIEW` with `https`/`http`/`geo`/`market` data, `DIAL` with `tel` data, `SENDTO` with `mailto`/`sms`/`smsto` data; data is required and shape-checked per scheme (no userinfo, whitespace, backslash or encoded-CRLF header injection), with no component or extras and no direct-call, settings or share actions. Rows are anti-spoof labelled `Custom action · <verb>`: command query results carry the scheme class only, the owner drawer names the exact destination. The web template is https-only with a plain host. File roots are canonicalized (`..`/symlinks resolved) before storage and search, app-private/system roots (`/data/data`, `/data/user`, `/proc`, …) are rejected, and symlinked children escaping the root are never listed. `searchProvidersQuery {query, limit?}` ranks exact title, prefix, alias, substring, subtitle, then fuzzy-only app matches and web, then fuzzy score, frecency score and provider order (apps fuzzy-match with smart case); contacts/files kinds are skipped with `grant_required` unless the caller holds contacts/files authority, and contacts is unavailable in the hardened build (no contacts permission declared). `searchProviderExecute {providerId, actionId, query?}` revalidates at fire time; file results are informational (`unsupported`). Drawer search shows non-app provider rows under the app rows.

Profiles: `profilesList` reports named views over the shared page set (absent namespace means one implicit all-pages `default` profile, `materialized:false`), visible and unassigned pages. `profilesUpdate {patch:{upsert, delete, activeProfileId, saveCurrentAs}}` materializes on first write; deleting the active profile requires setting another active profile in the same patch, and a profile referenced by a context mode cannot be deleted until the mode is updated. An upsert removing the selected/home page repairs the top-level selection into the active profile; page deletion does the same. `profileSwitch {profileId, dryRun?}` applies active profile, selected/home page and theme in one revision and emits `profileChanged`. Pages outside the active profile leave paging/indicators but stay MCP-editable; explicit `selectPage` to a hidden page still renders it. New pages join the active profile; page deletion repairs profile references.

Context modes: `contextModesGet`/`contextModesUpdate {patch:{upsert, delete}}` manage bundles (profile, theme, dock override, cards-quiet, DND filter, gesture override) with `timeWindow`, `batteryBelow`/`batteryAbove`, `charging`, `wifiConnected`, `wifiSsid` and `locationRadius` triggers (all must match; highest priority wins). Bundle holders see trigger kinds only; SSID/location values need owner or explicit `command.contextModesGet`, and both trigger kinds report unavailable in the hardened build (no location permission declared; SSID is redacted without it). Evaluation runs in the automation service (broadcasts plus a 60-second period while trigger modes exist) and on home resume, with a 5-point battery hysteresis band, dwell before auto-deactivation, and cooldown between auto switches; auto-switching is quiet and journaled as metadata. `contextModeActivate {modeId?, overrideMinutes?, dryRun?}` manually activates or deactivates; both hold for `overrideMinutes` (default 240) against trigger evaluation, so a still-matching trigger cannot immediately reactivate a hand-deactivated mode. Deactivation restores the pre-mode profile, theme and mode-set DND; chained switches (manual or auto) preserve the original pre-mode composition. Upserting the active mode reapplies its composition in the same revision (removals revert); disabling the active mode deactivates it with manual-override protection; deleting a mode revokes its DND and gesture pins. A mode's DND portion is pinned only by a DND-authorized save (owner, explicit `command.dndSet`, or `commandDnd` script/rule): an `launcher.edit.v5`/`commandContextModes` save updates composition but never pins (`dndPinning: not_authorized`), a config-file edit unpins it (`dnd_not_pinned`), and activation by a caller without DND authority applies profile/theme/dock/quiet while reporting the DND portion `dnd_not_authorized`. Unknown Wi-Fi state (no connectivity service/capabilities) reports the `wifiConnected` trigger unavailable instead of guessing disconnected. Cards-quiet suppresses home card rendering only; cards stay listable over MCP.

DND: `dndGet` reports the interruption filter, `policyAccessGranted`, `canSet`, state (`available`/`read_only`/`unavailable`) and the Settings recovery action. `dndSet {filter}` returns honest `applied` (verified by re-read), `requested`, `permission_required` or `unavailable`. This release declares `ACCESS_NOTIFICATION_POLICY` — special access the owner grants/revokes in Android Settings, default ungranted, no notification-content access (the notification listener stays undeclared); without the declaration the owner could not enable DND setting at all. Merged permission total rises 21 to 22.

Grants (G1): new bundles are new IDs only — `launcher.read.v4` (T4 reads), `launcher.edit.v5` (T4 reads/edits/switch/activate), `device.read.v2` (adds `dndGet`), `events.read.v3` (adds `profileChanged`/`contextModeChanged` metadata to the change feed; legacy and v2 epochs never receive them). `searchProvidersQuery`, `searchProviderExecute` and `dndSet` are explicit `command.*` grants only, in no bundle. Existing bundles gain nothing. Scripts need the dedicated buckets `commandGestures`, `commandProfiles`, `commandContextModes`, `commandChangeFeedT4` (which unlocks the journal commands at the T4 feed epoch), plus — split in 0.44.1 — `commandSearchProviders.update` (registry get/update), `commandSearchProviders.query` and `commandSearchProviders.execute`, and `commandDnd` (set, also reads) versus `commandDnd.read` (read only); the single `commandSearchProviders` bucket is retired and grants nothing. `commandContextModes` does not carry DND: pinning/applying a mode DND portion and authoring `toggleDnd` additionally need `commandDnd`. Automation actions `switchProfile`/`activateMode` need their own action capabilities and are denied to widgets; `activateMode` applies the DND portion only with `commandDnd`. Visual rules gain state events (connectivity, screen, userPresent, packageChanged, interruptionFilter, bluetoothState, ringerMode, powerSaveMode, nightMode, profileChanged, contextModeChanged) and commands (`profileSwitch`, `contextModeActivate`, `selectPage`, `themeApply`) with policy grants computed from the rule's commands (a rule's `contextModeActivate` carries no DND authority, so its DND portion reports `dnd_not_authorized`); saving a rule that uses T4 vocabulary requires `launcher.edit.v5` or matching explicit grants, so existing rule-save holders gain nothing silently. State snapshots fill `profileId` and add `contextModeId` inside the already-gated launcher section; capabilities list the T4 features with their blockers.

## Bridges

Termux, Tasker, Muse, roles/shortcuts and share routing are
disabled by default, owner-enabled on the phone, and classified
like every other command: explicit grants or the new
`apps.read.v4`/`apps.launch.v2` bundles, dedicated script
buckets, widget/custom denial, dormant-holder suspension on
enablement. See [Bridges](bridges.md) for enrolment, allowlists
and honest outcomes.

## Policy core (0.45.0)

Five T5 commands (272 tools, no new Android permissions, merged total stays 22): `policyGet`, `policyUpdate`, `policyValidate`, `policySimulate`, `policyConfirm`. Owner-only authoring (owner UI or owner token; confirmation and the emergency-disable toggle are phone-UI only). Explicit `command.policy*` grants and the `commandPolicy` script bucket are inert — listed for catalogue completeness, hidden from scoped catalogues, denied in the pipeline — because a scoped holder that could rewrite policy could remove restrictions on itself. Scripts, HTML widgets and custom apps are denied whatever they hold. All five work in safe mode: policy is recovery surface.

Policy is restrict-only by construction. Rules are evaluated in the actor pipeline after classification, grant/token, read-only and safe-mode checks, on every entry point: MCP, HTTP JSON, WebSocket, owner UI commands, script `context.request`, HTML-widget and custom-app bridges, automation actions (script-returned and direct dispatch), visual rules, gesture mappings, context-mode trigger activation (system actor), job inner commands at execution, verified-action inner commands, layoutApply inner operations, agent-card actions and drawer search-provider execute. Evaluation can only turn an already-authorized call into a denial (`policy_denied` with rule id and reason, or `policy_requirement_unmet`); there is no effect that grants, widens a grant, or skips another check, and no arbitrary code, regex, arithmetic or string functions — closed vocabularies, at most 64 rules, O(rules) evaluation. Direct owner-touch launcher navigation (app tiles, dock, drawer open/search) is not a command path and is not policy-gated. External config-file edits cannot be policy-denied either; they are contained by activation pinning and journaling, as before.

A rule is `{id, effect, enabled?, commands?, families?, actions?, actors?{kinds, ids}, when?, require?, reason?}` with at least one target list. Command targets are exact types or `{type, selectors}` cell narrowing; families are a closed alias list (`inputInjection`, `smsSend`, `layoutMutation`, `privilegedWrite`, `bridgeRun`, `notificationAct`, `contentWrite`, `deviceControl`, `config`, `tokens`, `mutation`, `readOnly`, …) covering both command cells and automation-action cells — a `smsSend` family rule covers the `smsSend` command and the `sendSms` action, and validation warns when an exact-type rule has an action twin it does not cover. Effects: `deny` (deny-overrides), `require` (conditions accumulate), and `allow` (allow-with-conditions: if any allow rule targets the call, at least one must fully match or the call is denied). `when` is a conjunction of typed predicates over server-side context only — `timeWindow` (HH:MM, wraps midnight), `daysOfWeek` (Mon=1), `screenOn`, `keyguardLocked`, `phoneInHand`, `foregroundPackage`/`foregroundPackageIn` (exact accessibility source only, never the coarse usage estimate), `activeProfileId`, `activeContextModeId`, `charging`, `batteryBelow`/`batteryAbove`, `safeMode`, `grantHeld`, `mutating`. Context is sampled lazily, only for fields a target-matching rule references. Unknown context fails closed both ways: a deny/require rule matches unless a predicate is known false, and an allow gate passes only when every predicate is known true. Unknown predicates/fields/values are rejected at authoring; a stored rule that no longer validates becomes a matching deny and policy reports degraded — rules are never skipped. A stored document that cannot be parsed at all, with no last-good copy, denies mutating calls for every actor except the owner UI (and protected recovery) until the owner repairs it; degraded state surfaces in `policyGet`, owner `capabilities`, and the phone Policy dialog.

Requirements (`require`): `snapshotWithinSeconds` (a state snapshot by the same actor within the window whose relevant sections were actually available — layout/config families need the launcher section at the current config structural revision, notification families need notifications available, not `grant_required`), `ownerConfirmation` (owner approves on the phone; the approval is single-use, HMAC-bound to actor, target, canonical arguments and policy revision, expires in 120 s; pending requests expire in 10 min and are capped), `dryRunFirst` (the same call first run with `dryRun=true`, or `policySimulate` with `recordDryRun`, bound to actor, canonical arguments and config structural revision, 10 min), `rateLimit {maxCalls, windowSeconds, scope: actor|global}` (admitted executions, persisted privately), and `undoJournalEnabled` (always true; stated explicitly). A dry-run request is a preview, not the mutation: deny/allow/context rules still apply to it, requirements are reported rather than enforced, and nothing commits except the dry-run binding itself. Capability probes (visibility checks, debugger/rule preview) evaluate policy purely: no confirmation creation, no claims, no audit. Pre-checks (control-plane pre-validation, job submission, verified-action inner pre-check) create the pending owner confirmation when that requirement blocks, but claim nothing. The execution check is the one committing check per call: rate slot and approval are claimed atomically under the policy lock, and dispatch/handler re-checks carrying the same server-generated execution identity — minted at the dispatch entry and threaded through the command object and audit frame, never derived from the client-supplied `requestId` — recognise the claim instead of claiming again (the last rate slot stays usable and a claimed approval is recognised, while a distinct dispatch, including one replaying the same `requestId` and arguments, claims a new rate slot and can reuse neither). Rate limits, confirmation/dry-run bindings and per-actor pending caps key on the effective actor, so job wrappers and owner-UI surfaces neither reset budgets nor break bindings; `policySimulate recordDryRun` records only for the caller's own effective actor, binds to the real call shape, and is refused on a policy deny (recording requires a non-empty unmet set of only `dryRunFirst`, or an otherwise allowed call, and no deny). Policy attaches in `Application.onCreate` for every entry point and fails closed when unattached (protected owner recovery excepted); safe-mode runtime state flows through the pipeline into policy context, unknown failing closed. Rules may selector-narrow by applied target (`contextModeActivate` by `modeId`, `profileSwitch` by `profileId`, plus page/component/script/filter/widget targets), trigger activation checks the fresh target inside the configuration lock, and active-mode reapply/deactivate or active-profile switch inside update commands is checked as the applied target. The phone Policy dialog's confirmation and emergency-toggle controls require a real owner touch like agent cards: semantic, accessibility and coordinate interaction is refused for every actor and stale dialog views are deregistered on dismiss/re-render.

Protected recovery is always available to the owner: `policyGet`/`policyUpdate`/`policyValidate`/`policySimulate`/`policyConfirm`, safe-mode-entry `restart`, `undoList`/`undoPreview`/`undoApply`, `capabilities`, `controlStatus`, `activityRead`, `presenceGet`, `diagnostics`, `automationStatus`, `remoteAccessInfo` and token revoke/rotate skip policy evaluation under an owner actor, and validation rejects rules that could match them for owner actors (plain `restart` and token catalog/list/create/update may still be ruled by selector). Rules scoped to non-owner actors may restrict protected types for those actors. The owner is otherwise subject to policy like everyone else; the phone-only emergency-disable toggle (Settings → Automation → Policy) suspends enforcement entirely.

Storage is private security-policy state (`filesDir/control/policy.json` plus confirmation/rate/dry-run/key siblings): never in the public config document, never in backup, sync or undo, so a config writer, restore or rollback can neither weaken nor replace it. `filesDir/control/` and `filesDir/state-snapshots/` are protected from file commands (read/write/list/mkdir/copy/move/delete/search/stat, including ancestor and symlink paths). `policyUpdate {document, expectedRevision}` is compare-and-swap against the revision from `policyGet` (`policy_revision_conflict` on mismatch); updating invalidates pending confirmations. `policyValidate {document}` returns errors, twin warnings and the would-be revision without storing. `policySimulate {commandType|action, request?, actorKind?, actorId?, scriptGrants?, contextOverrides?, document?, recordDryRun?}` explains a decision — grant verdict, policy verdict, matched rules with per-predicate outcomes, unmet requirements, context used — with overrides labelled hypothetical; a simulation never authorises a real call. Policy denials are audited with minute-window coalescing like other denial classes (inner/action denials get their own linked row); authoring is audited as the traced command with the document projected to a revision hash, never rule text. Capabilities list the `policy` feature and, owner-only, the policy state block. Downgrade: older builds ignore the private policy files and enforce nothing — policy is not a downgrade-proof control.

## Chrome settings

`chromeGet` (MCP `dikciz_chrome_get`) reads the native chrome configuration — `dockMode`, `dockCount`, `pageIndicatorMode`, ordered `chromeShortcuts` — plus `usageAccessAvailable`. It returns configuration only, never the dock app list or usage data. `chromeSet` (MCP `dikciz_chrome_set`) partially updates it: at least one field is required, omitted fields keep their values, and `chromeShortcuts` replaces the whole mini-shortcut row. Values and bounds are defined in [configuration](dikciz-configuration.md#native-chrome-dock-page-indicators-and-mini-shortcuts). The saved result carries a `downgradeWarning`: builds before 0.40.0 preserve `launcher.chrome` but ignore it. Both commands are `LAUNCHER.chrome`-bucket registry cells denied to HTML widgets and custom apps; scripts need the separate `commandLauncherChrome` grant — an existing `commandLauncher` grant does not include chrome, so scripts that gained chrome access through it in 0.40.0 lose it until the owner adds `commandLauncherChrome`. Empty `chromeShortcuts` combined with `pageIndicatorMode: "hidden"` would leave no touch path to the drawer or settings, so that combination renders one launcher-control pill anyway; the saved configuration is unchanged and the `chromeSet` warning says so. Token access is through the `launcher.read.v2`/`launcher.edit.v2` superset bundles or explicit `command.chromeGet`/`command.chromeSet` grants — `launcher.read` and `launcher.edit` are unchanged and do not include chrome. `chromeGet` works in safe mode; `chromeSet` is blocked there.

The listeners themselves live in the home activity; a `specialUse` foreground service (existing foreground-service permission) only holds the process at foreground importance so Android does not kill it while other apps are foreground. Its ongoing low-importance notification says whether the listeners are actually running, and its Stop action is a persistent opt-out. The same opt-out is the keepalive switch in control settings and the `listenerKeepaliveGet`/`listenerKeepaliveSet` commands (MCP `dikciz_listener_keepalive_get`/`dikciz_listener_keepalive_set`, `CONTROL_KEEPALIVE` bucket, script grant `commandControlKeepalive`, no token bundle — explicit `command.listenerKeepaliveGet`/`command.listenerKeepaliveSet` grants only; both work in safe mode). With keepalive off, Android may kill the listeners while Frecency is backgrounded until Home is reopened. A notification Stop holds for the process even if persisting the opt-out fails — the watchdog does not restart the service against the still-enabled record; only an explicit re-enable (settings switch or `listenerKeepaliveSet` with `enabled:true`) clears it. `listenerKeepaliveGet`/`listenerKeepaliveSet` report `keepaliveRunning` for the state after the change, not the pre-change service state. The service stops when the home activity is permanently destroyed, when another launcher becomes the default Home while Frecency is backgrounded, and on launcher handoff; it survives activity recreation and listener restart. Accept loops survive transient failures with backoff, and a watchdog rebinds a dead listener without reopening Home, so using other apps no longer leaves the MCP backend answering 502 until Home is reopened.

Dock identity is usage data, and every automation surface gates it on usage authority — being able to run `appCatalogue` with `sort: "foreground"` (owner, `apps.read`/explicit usage grant, or a `commandDataRead.usage` script). Dock entries carry opaque semantic IDs (`launcher:dock:<slot>`), never package names. Without usage authority — a bare `ui.read`/`ui.control` or `screen.capture` token, an explicit snapshot/screenshot grant, or a `commandUiControl` script — the semantic snapshot and the accessibility snapshot (`accessibilitySnapshot`, including the snapshot handed to a script's accessibility-window event handler) both show the dock's entry count and slot geometry with labels and text redacted, `screenshot`/`displayScreenshot` and display image streams paint the dock row's pixels out of the frame while a Frecency window is foreground, and long-pressing a dock slot is denied (`capability_denied`) in all its forms — semantic `longPress`, accessibility `longClick`, and any accessibility gesture (tap, hold, swipe or two-finger swipe) starting in or near the row whose press can dwell at or above 200 ms, including a long-duration tap, a slow swipe and the default humanized tap/swipe — because its dialog names the app and package. Such an actor cannot read the ordered recents list from these surfaces; it can still short-tap or click a slot if it otherwise holds tap authority, and the launched app becoming foreground is the accepted consequence of that tap. The owner's on-screen accessibility labels are unchanged, and a dialog the owner opened is ordinary visible-screen content. The default dock mode remains `recents` by owner choice: anyone who can see the Home screen sees recent apps.

## Page grid

`gridSet` replaces the grid used by every page. It takes `columns`, `rows`, `gapDp`, and `outerPaddingDp`, and returns the saved grid. The MCP form is `dikciz_grid_set`.

Grid changes reflow widgets across every page before saving. Full-width HTML shrinks with the column count. Collisions relocate to the first fitting free cells; items that cannot fit are evicted in saved order. Apps remain installed when their shortcuts are evicted. The result includes `evictedWidgets`, an array of `{"pageId":"home","id":"shortcut-id"}` records, empty when nothing was removed. Widget removal also cleans up its scoped state. Settings and all command bindings use this same procedure.

```bash
python3 scripts/dikciz-control.py websocket gridSet \
  --arguments '{"columns":4,"rows":6,"gapDp":8,"outerPaddingDp":12}' --port 19101 --pretty
```

The same four fields are editable in the launcher under **Settings**, in the **Page grid** section.

## HTML widget JavaScript

A placed HTML widget receives `window.dikciz`, `selfWidget`, and `dikciz-ready` once its native message channel connects.

```javascript
window.addEventListener("dikciz-ready", async () => {
    const result = await dikciz.command("diagnostics");
    document.querySelector("#status").textContent = Object.keys(result).length;
});
```

`dikciz.request(document, options)` returns the complete command result/error envelope. `dikciz.command(type, fields, options)` returns its result or rejects with an error retaining `code`, `message`, `requestId`, `revision`, `permissionRequest` and the raw `response`. Both accept `options.responseTimeoutMilliseconds`; the default is at least 60 seconds or the operation timeout plus five seconds, and zero disables the response timer. A response timeout does not cancel dispatched work. `dikciz.dispatch({ actions })` uses the same typed action executor as Lua. `dikciz.fitContent()` asks the native frame to measure the current DOM.

`diagnostics` includes `htmlWidgetResources`: active renderer count, total UTF-8 bytes for generated documents on the selected page, and the configured per-page renderer and document-byte limits. These are launcher-owned resource inputs, not a claim about opaque Chromium process memory.

`selfWidget` and `dikciz.selfWidget` expose the current ID, page, full address, logical `cell`, state, and `get()`, `patch(values)`, and `patchState(values)` helpers. A widget document reports `cell`, never device pixels, so a widget author never persists a coordinate that rotation would invalidate. `dikciz.pages()` returns pages by ID, page address, and `home`. `await dikciz.home()` and `await dikciz.widget(address)` read current records after a configuration change.

Use `await dikciz.patchWidget(address, values)` for a full named-widget patch, or `await dikciz.patchWidgetState(address, values)` for its persisted state. Addresses are human-readable, for example `2H1V-weather-card`. A target on the current page receives `dikciz-state` without a document reload. A target on a different page is not treated as live DOM. Its saved state is available through `selfWidget.state` when that page is selected and its widget renders.

State patches keep the current document alive. Listen for `dikciz-state`:

```javascript
window.addEventListener("dikciz-state", event => {
    document.querySelector("#status").textContent = event.detail.status;
});
```

`dikciz.onEvent(listener)` receives matching native and custom events while the widget is rendered. It returns an unsubscribe function. The same document is sent as a `dikciz-event` window event. Select events in the widget's `eventSubscriptions` JSON field.

Publish a custom event with:

```javascript
await dikciz.emitEvent("weather.refresh.completed", { updatedAt: Date.now() });
```

Custom names are 1 through 128 characters, start with a letter, and use letters, digits, `.`, `_`, `:`, or `-`. Lua uses its matching `emitEvent` action.

The direct action vocabulary is `accessibilityAction`, `accessibilityGesture`, `accessibilityGlobalAction`, `selectPage`, `patchWidget`, `patchState`, `patchDom`, `launchApp`, `appAction`, `postNotification`, `sendSms`, `explicitIntent`, `emitEvent`, `mediaControl`, `setMediaVolume`, `notificationControl`, and `lockDevice`. `appAction` takes an `action` and a `component`. A script action has no selected page, so it rejects `addShortcut`. `sendSms` takes a dialable `recipient` and a `body`, and needs the `SEND_SMS` permission that `automationStatus` reports as `smsSend`. Android can save messages sent by non-default SMS apps into its SMS provider. This legacy typed action confirms submission only; use tracked `smsSend` and `smsStatus` for duplicate protection and sent/delivery evidence. `accessibilityAction` requires the current `snapshotId`, a `nodeId`, and one supported `action`; `setText` also requires `text`. Current policy and Android access decide whether an action can complete.

`patchDom` takes `widgetAddress`, a CSS `selector`, and a `values` object containing one or more of `text`, `html`, `value`, `className`, or `attributes`. It changes only a currently rendered HTML document and does not persist source or state. A target that is not rendered returns `target_not_rendered`.

For a complete event, Lua, HTML bridge, state, and action walkthrough, read the [scripting tutorial](scripting-tutorial.md).

`lockDevice` returns `device_admin_inactive` when Android Device Administration is not active. It does not open Android Settings. Open **Settings**, then **Automation**, then **Set up full device access** to request that access.

The native bridge holds at most 32 waiting requests and accepts at most one MiB of UTF-8 JSON per request. The supplied JavaScript API separately allows at most 32 outstanding promises, so ordinary `dikciz.command()` calls are backpressured before native saturation. Raw channel users can still receive `busy` when the native queue is full. Every rejected HTML command is logged as `web_command_rejected` with the HTML widget ID, HTML kind, and error reason, and is available through both log transports. A state patch does not reload the WebView. Replacing HTML, CSS, JavaScript, or the whole configuration can destroy the calling document. Lifecycle commands acknowledge their response after promise handlers run, before destroying that document.

## Logs and recovery

`scriptLogs` and `dikciz_script_logs` return at most 100 sanitized records from recognized local log files. They return timestamps, event names, script or HTML-widget IDs, kind, policy ID, action type, outcome, reason, and an optional diagnostic where present. Lua compile and handler failures retain the bounded, sanitized source-location message in `diagnostic` while their stable `reason` remains `invalid_lua`. Launcher-component records also appear, using their component name in the compatible `scriptId` field and a null kind. HTML console warnings and errors use the HTML widget ID and kind. Credential-shaped console values are redacted before either transport reads them. A renderer loss logs its widget ID. Frecency releases and recreates only the reported HTML widget in its existing native frame. The APIs do not return raw log lines, Lua source, script state, widget text, configuration, or event payloads.

Safe mode permits diagnostics, snapshots, logs, screenshots, UI dumps, reset, and normal restart. It rejects normal home edits, configuration replacement, shell, intent, and device mutation commands until Frecency restarts normally.

## Lab proof

```bash
make dikciz-automation-smoke
make dikciz-mcp-smoke
DIKCIZ_AUTOMATION_MUTATE=true make dikciz-automation-smoke
DIKCIZ_MCP_MUTATE=true make dikciz-mcp-smoke
make dikciz-test-accessibility
```

Both smoke targets probe the shared Frecency forward that `make dikciz-run` creates, so they default to host ports `19101` and `19102`. The default device ports are `19001` and `19002`, unless changed through the phone's control-port settings. The smoke probes also verify the expected device ports. When using custom ports, set `ANDROID_LAB_FORWARD_DEVICE_PORT` and `ANDROID_LAB_MCP_DEVICE_PORT` to match. Point them at another forward by overriding the host ports:

```bash
make dikciz-automation-smoke ANDROID_LAB_FORWARD_HOST_PORT=19001 ANDROID_LAB_MCP_HOST_PORT=19002
```

The mutation checks restore the original configuration. Use a focused `make dikciz-test-*` target for a particular UI or Android behavior.

The [client and script map](https://github.com/psyb0t/dikciz-launcher/blob/main/scripts/README.md), [live-test map](https://github.com/psyb0t/dikciz-launcher/blob/main/tests/README.md), and [Frecency source map](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/README.md) describe the implementations behind these commands.

## MCP documentation resources

MCP advertises packaged guides and recipes through `resources/list` and `resources/read`. Start at `dikciz://docs/index`, follow discovery cursors and fetch only the sections needed. Each page lists at most eight entries; each section contains at most 4096 UTF-8 bytes. The [resource guide](mcp-resources.md) owns the protocol, CLI examples and access contract. Tools remain the executable command interface.

## Request missing Android access

Recognized permission failures retain their error code and include `permissionRequest`. Ordinary commands accept the optional Boolean `autoRequestPermissions`, default `false`. Without opt-in, `state` is `permission_required` and no notification or dialog is created. With `autoRequestPermissions: true`, Frecency queues owner review. This option is available on WebSocket, MCP, HTTP and HTML bridge commands. WebSocket and HTTP put it in the error envelope; MCP puts it in `structuredContent` and its text instructions. Direct action results include it beside the denied action. Policy refusals and protected private files do not trigger prompts.

Use `requestDeviceAccess` on WebSocket or HTTP, or `dikciz_request_device_access` on MCP, with `requirementId` from `automationStatus.deviceAccess.requirements`. For Accessibility, pass `{"requirementId":"accessibility"}`. This explicit command starts owner review without attempting another action. Storage is `sharedStorage`, location is `locationForeground` or `locationBackground`, the Home selector is `homeApp`, and unknown-source installation is `installPackages`. Arbitrary permission names, messages and intents are rejected.

A missing grant returns `state: "user_action_required"`, `requirementId`, `notificationPosted`, `deduplicated`, `retryRequired`, `autoRequested`, `permissionName`, `packageName`, `promptState` and `instructions`. The phone receives an **Allow access** notification and a foreground consent dialog. If notifications are blocked, open Frecency to see the pending request. Same-access requests are deduplicated for 30 seconds. If the owner closed the review, another request during that cooldown returns `state: "request_dismissed"` and `promptState: "dismissed"`, without claiming delivery or opening another window.

Tell the owner to check the phone and review the named access. **Allow access** opens the Android permission or special-access screen. The owner chooses whether to grant it. Background location requires foreground location first. Granted, unavailable and on-demand capabilities cause no prompt. This flow cannot grant root to an unrooted phone. After a grant, read fresh status and explicitly retry the authorized operation. For a batch, inspect each action outcome and retry only the denied actions, because earlier actions may already have completed. Nothing runs automatically.

Consent controls expose `permission:allow` and `permission:dismiss`. A notification is not proof of a grant. Shell permission failures remain ordinary exit status and output; clients can identify the needed capability and call `requestDeviceAccess` explicitly.

### HTML document controls

An HTML widget is one programmable WebView document. Long press its content, background or `widget:<widget-id>:move-handle` to open the same whole-widget menu. Edit opens the saved HTML, CSS, JavaScript and state using `widget:<widget-id>:editor:<field>` controls. Page and widget locks apply. There are no `html-item:*`, `add-block` or card-preset controls. Whole-widget Delete removes the complete document and its owned files.

To edit only part of a document programmatically, read its saved source, change the intended markup or rendering code, and submit the widget update through the shared command path. Preserve unrelated source and state. DOM patch actions remain available for live changes; durable changes belong in saved source or state.

`deviceState` also returns battery temperature in tenths Celsius, voltage in millivolts and a `system` object. `memory` contains total, available and used bytes and low-memory state. `storage` identifies the app-data filesystem and reports total, free and available bytes. `cpu` reports available logical processors, system percentage when readable, and process-only `appPercentOfOneCore` plus `appPercentOfCapacity`. One-core percent can exceed 100 with parallel work; capacity percent divides by available processors. `appScope` is `dikciz_process`, excluding other apps and WebView renderer processes. `appSampleWindowMilliseconds` describes the interval; samples need at least 250 milliseconds. `cores` has at most 64 records with ID, nullable online state, current/maximum frequency in kilohertz, and nullable usage percent. Frequencies are clocks, not utilization estimates. Protected system counters report `reason: android_restricted` and `permissionRequestAvailable: false`; ordinary Android permissions cannot unlock `/proc/stat`. Core inventory source and truncation are explicit. `sensors` contains total count, at most 64 hardware records and a truncation flag. It explicitly identifies this as inventory without live readings. All entrypoints use the same native executor.

The `intent` command also accepts optional `data`, an absolute Android intent URI of at most 2048 characters without control characters. Browser search cards use `intentType: "activity"`, `action: "android.intent.action.VIEW"` and an encoded HTTPS search URL in `data`. URI dispatch uses the same activity-launch observer and Android permissions across all entrypoints. An installed app must handle the action and URI; dispatch acceptance is separate from verified foreground launch.

`homeGet` includes `memberCount` for app groups, and `widgetGet` returns their ordered `components`. For HTML widgets, `widgetGet` reads the saved document and includes `source` with `html`, `css`, and `javascript` for callers with configuration-read access. A widget-only token can read metadata and state through this command.

HTML widget `state` and `itemStates` are assembled from page/widget-owned state files. `automationDispatch` with `patchWidget` accepts `values.itemStates`, a map of instance ID to state object; merge the current map when updating just one instance. `widgetGet` returns `itemStates`, `eventSubscriptions` and the wrapper `storagePath`. JSON `patchWidget` can replace `eventSubscriptions` with a strictly validated array of at most 128 entries; preserve existing entries when extending it. HTML offers `selfWidget.itemFor(element).patchState(values)` for a queued update that preserves siblings. The same validator and state store serve Lua, HTML, WebSocket, MCP and HTTP. Removing an optional namespace marker and state entry in a source update removes its owned files; native widget deletion removes the complete document and all its state files. See [instance ownership](dikciz-configuration.md#html-instance-state-and-files).

### App icons

`appIcon` accepts a launchable `component` from `appCatalogue` and optional `sizePixels` from 16 through 128, default 64. It returns `component`, `mimeType: "image/png"`, `width`, `height` and `pngBase64`. Missing launchable activities return `native_record_not_found`; malformed components and sizes fail validation. Icons come from Android package resources. No APK extraction or storage permission is needed.

HTML uses `await dikciz.command("appIcon", {component: app.component})`, then sets an image's `src` to `"data:image/png;base64," + result.pngBase64`. Request only visible app icons and cache them within the document. WebSocket and HTTP use the same command; MCP exposes `dikciz_app_icon`.

### Hardware capture and live readings

Hardware sensor snapshots, current location, camera capture, microphone recording and speech are shared native commands across network, HTML and Lua bindings. See [hardware commands](native-device-control.md#sensors-camera-microphone-and-speech) for schemas, capture paths and Android restrictions.

Use [raw sensor sessions](native-device-control.md#raw-sensor-sessions) for ordered device readings, per-caller cursors, optional WebSocket batches and loss reporting.

Live linear acceleration events carry the latest sample and, when pending samples were coalesced, the strongest earlier sample and its timestamp. See [event replay](event-replay.md#access-and-delivery) for the payload fields and delivery limits.

HTML receives `dikciz-visibility` with `{visible}` when its native page or window visibility changes. `selfWidget.visible` exposes the current value. Use this for foreground work because neighboring pages can be preloaded before selection.

### Speech and additional hardware commands

[Speech recognition](speech-recognition.md) documents availability, modes, language, deadlines, cancellation, results and Android errors. [Hardware controls](hardware-controls.md) covers torch, vibration, settings read-back, Bluetooth, USB, NFC, Wi-Fi, audio and camera discovery. These use the same ordinary command path in HTTP, WebSocket, MCP, HTML and Lua. The [command reference](command-reference.md) lists discovered schemas.

[Shell sessions](shell-sessions.md) provide incremental output through every ordinary binding, including HTML and Lua, with reconnectable cursor reads and explicit history gaps. [Speech models](speech-models.md), [audio sessions](audio-playback.md), [durable jobs](command-jobs.md), [notification management](notification-management.md) and [peripheral guides](index.md) describe the additional procedures. JSON state patches preserve nullable API results using the same saved-state format.

Read-only actors (for example a read-only custom app or SOS preview) hide mutating tools in discovery, and the trusted executor flag blocks direct writes and permission prompts with `read_only_violation`. Tool arguments cannot disable it; other owner entrypoints retain their configured access.


## Activity and recoverable automation

[Activity and resources](operations.md) describes persistent command metadata, measured resource use, best-effort cancellation and visual automation rules. Commands and MCP tools share these implementations across every ordinary binding. Token expiry, rotation, request limits and exact SMS address restrictions are described in [remote access tokens](remote-access-tokens.md).

The event journal persists its epoch, sequence, retained events and configured limits in private SQLite storage. Rapid Android accessibility content changes in one window are grouped into a single update per second, with the latest pending change retained. Window transitions are published immediately, and explicit screenshots and snapshots still read the current display. Process restart preserves replay while normal retention still expires old records. The eventConsumerRead command resumes from a named consumer's durable acknowledged cursor without advancing it. After handling a page, call eventConsumerAck with its nextCursor. Acknowledgements cannot move backwards or beyond the last dispatched event. Inspect historyGap and lostEvents before processing. Acknowledgement does not run or retry side effects.

Use eventConsumersList to page through up to 64 named consumers and eventConsumerForget to remove one. Consumer administration requires owner access. Names contain 1 to 80 letters, digits, dots, underscores or hyphens, beginning with a letter or digit. These commands use the same validation, Android access checks and response contracts through HTTP, WebSocket and MCP.

Background scripts accept `language: "javascript"` through the existing configuration commands and run through the same `automationTrigger`, event subscriptions and script-status/log paths. The native create control is `script:create:javascript`; existing `lua-script:*` editor IDs remain stable for both languages. See [background JavaScript](background-javascript.md).

## Classification, actors and activation (0.39.0)

Every command type is classified by selector cell `(commandType, selectorPredicate)` over all 249 types, and the 17 automation actions likewise. Each cell carries a bucket (data read/write split by resource domain), a script bucket grant, HTML-widget and custom-app verdicts, safe-mode status and honest readOnly. One actor pipeline enforces the classification at every entry point (MCP/HTTP/WebSocket, local commands, owner-UI surfaces, HTML bridge, custom-app scoped commands, script `context.request` and returned actions, visual rules, simulate/preview, jobs and other wrappers with inner re-check at execution, notification redeem, restore/sync/external-file). Unknown types and invalid selectors deny non-owner actors with `capability_denied`; a tap on placed content is not owner authorisation for a script-chosen action.

Scripts need the bucket grant for each command family they use (`commandDataRead.<domain>`, `commandDataWrite.<domain>`, `commandAudit`, `commandDeviceControl`, `commandWrapper`, and peers alongside the existing `commandShell/Install/Tokens/Config/Launcher`). HTML widgets and custom apps have no grants and keep only their allowlisted cells. Safe mode is a registry property and excludes content-bearing reads; recovery commands remain.

Token delegation is attenuated against the parent token (semantic probe over the cell corpus), `owner` is ungrantable by non-owners, restricted `smsAddresses` require non-empty subset children, and parent disable/narrowing/revocation effectively disables descendants (`effectiveEnabled`/`disabledReason` in token list metadata). Subtrees share the nearest finite ancestor rate cap.

Owner scripts, rules, HTML widgets and custom apps are pinned by whole-unit hash in private storage and stay inactive after any component change (including the 0.39.0 upgrade) until explicitly activated by the owner. Saving configuration never pins, and scoped tokens/scripts/restores without `activateAutomation` never pin. Activate exact units with `resourceControl` `target:"activation"`, `units:["script:<id>", ...]` (owner credential or phone UI only; Operations > Resources lists inactive units with diff summaries and per-unit Activate). `expectedHashes` maps each unit key to the `currentHash` from `inactiveUnitDetails` that the owner reviewed; when present it must cover exactly the requested units, and any unit changed since review refuses the whole request with `activation_changed_since_review` and pins nothing. The phone surfaces (on-widget card, Operations > Resources) always send it. `automationStatus` lists `inactiveUnits` and `inactiveUnitDetails`. Bundled widgets are grandfathered, including unedited copies of older bundled source versions after an APK update changes the shipped source. An inactive HTML widget shows a native Activate / Not now card on the widget itself; Activate confirms the exact unit and what changed, pins it through the same owner-UI activation path, and a data widget then raises its consent card. See HARDENING.md for the full contract and breakage list.

## Privileged bridges (0.47.0; Shizuku removed 0.52.0)

Six commands cover accessibility gesture/global actions,
important-notification projection and media control,
administered by owner-only `privilegedGet`/`privilegedUpdate`
with phone-only mutation. The Shizuku facade and its seven
tools were removed in 0.52.0. All surfaces are off by default
behind phone-only gates with dormant-holder suspension on
enable; notification policy and grants are specified in
[Privileged bridges](privileged-bridges.md). Notification
events are metadata-only; the command reference lists the
schemas.

## Data surface (0.48.0)

Six commands cover read-only content projections
(`dataProjection` kinds agenda/contacts/frecency/notifications/
device/clock/weather, each its own cell, script bucket and explicit
grant; placed widgets only under per-widget consent bound to
address + source hash), a metadata-only file index over
owner-enrolled bounded roots (`fileIndexStatus`,
`fileIndexRebuild`, search `collection:"files"` under the new
`files.read.v2` bundle only), and hysteresis sensor triggers
(`sensorTriggerStatus`, `sensorTrigger` events with coarsened
value bands, new `sensors.read.v2` bundle and `sensorTriggers`
automation capability). Administration
(`dataSurfaceGet`/`dataSurfaceUpdate`) is owner-only;
enrolment, consent, roots and reset are phone-only. Only
`READ_CALENDAR`/`READ_CONTACTS` are re-declared and enrolment
is a second gate before Android permission. Specified in
[Data surface](data-surface.md); the command reference lists
the schemas.

## Playbooks and app state machines (0.49.0, review fixes 0.49.1/0.49.2)

Seventeen commands cover executable definitions on shared
storage (`Dikciz/playbooks`, `Dikciz/app-state-machines`):
list/read/validate/save/delete, owner-only activation pinning
the exact revision, verified run/rollback with dry-run,
idempotency and run history, and per-app state machines whose
passive transitions derive from the event journal while
action-bearing transitions stay pending until an authorized
advance. Actions are a closed allowlist (accessibility action,
app launch/app-info, select page, notification dismiss/snooze,
wait); every inner dispatch re-runs the full actor pipeline
under the originating actor, with all-or-nothing grant
pre-checks, policy families `playbook`/`appStateMachine` and
presence gates. Review fixes: idempotency rechecked inside the
execution lock, machine guards evaluated live, journal-gap
reset/report, rollback from stored run data only, no
derivation/detection oracle through inactive definitions,
expected-state-before-goal resolution, rollback validated
before dispatch, and truncated/filtered sources never prove
absence or a false not-found Present predicate. New bundle `playbooks.read` only; execution,
authoring and run history are explicit-grant only, activation
grants are inert for scoped holders. Specified in
[Playbooks](playbooks.md); the command reference lists the
schemas.


## Lifecycle (0.50.0)

Eleven commands: `lifecycleGet`/`lifecycleUpdate` (owner-only
administration; material configuration phone-only, revision CAS),
`lifecycleStatus` (watchdog/listener health, update/backup/sync/
token summaries; scoped view carries no paths, URLs or
credentials), `updateCheck` (owner-configured GitHub/manifest
source, check only, never downloads or installs),
`packagesWatch`, `nasBackupRun` (encrypted archive to the
phone-configured folder/https target, sha256 read-back, pattern
retention, dry-run cell), `configSyncStatus`/
`configSyncPublish`/`configSyncApply` (versioned manifest,
mandatory local/remote CAS, conflict refusal, owner-only force,
activation gating on apply), `tokenLifecycle` (status/pruneExpired
cells) and `listenerHeal`. New bundle `lifecycle.read` only;
egress/backup/sync/heal/token operations are explicit-grant only;
script buckets `commandLifecycle.read`/`.run` and
`commandTokenLifecycle`, admin inert; widgets/custom apps denied.
Material configuration suspends pre-existing holders until phone
reaffirmation (dormant grants). Owner `capabilities` carries the
`health` block and, for owner-over-network callers, a scoped-token
hint. See [Lifecycle](lifecycle.md); the command reference lists
the exact schemas.

## Settings and diagnostics commands (0.50.5)

Sixteen command types (345 MCP tools after the 0.52.0 Shizuku removal) add typed settings and
diagnostics. Settings: `loggingGet`/`loggingSet`,
`limitsGet`/`limitsSet`, `appearanceGet`/`appearanceSet`
(`scope`: `widgetDefault`, `background`, `themeFile`),
`scriptManage` (`create`, `update`, `delete`, `enable`,
`setSource`), `scriptAuthorityManage` (`policyUpsert`,
`policyDelete`, `subscriptionUpsert`, `subscriptionDelete`),
`controlPortsGet`/`controlPortsSet`, and `tsnetSet`.
Diagnostics: `launcherLogsTail`, `crashLogs`, `tsnetStatus`,
`listenerStatus`, and `diagnosticsBundle`.

Authority split. `limitsSet`, `controlPortsSet`, `tsnetSet`, and
`scriptAuthorityManage` are sensitive owner-only rows: effective
owner UI or owner token only, explicit scoped grants are inert,
and they are in no bundle. `controlPortsGet` is non-sensitive and
never returns a file path; `controlPortsSet` has no listen-address
field (the address is phone-only) and schedules a listener restart
after the response. `tsnetSet` has no auth-key field; enabling an
unenrolled node is phone-only, and enabled/hostname/tags changes
on an enrolled node are sensitive owner-only. `appearanceSet` with
`scope: themeFile` is refused (no undo pre-image exists for theme
files); `appearanceGet`/`appearanceSet` for `themeFile` pass only
with an explicit grant, never via a bundle. `loggingSet` enforces
hard caps (retention 1-90 days, total bytes 64 KiB-128 MiB,
script-error notification interval 10 s-1 h); `limitsSet` enforces
per-field hard caps. All settings writes go through whole-config
validation, CAS (`expectedConfigRevision`), and the undo journal.

Bundles (new IDs only; existing bundles gain nothing):
`launcher.read.v5` adds `loggingGet`, `limitsGet`,
`appearanceGet`, and `controlPortsGet` to the read surface;
`launcher.edit.v6` adds those reads plus `loggingSet` and
`appearanceSet` (non-themeFile scopes); `diagnostics.read` grants
the five diagnostics tools. `scriptManage` is explicit-grant or
script-bucket only, in no bundle.

Classified patch updates (`bridgesUpdate`, `privilegedUpdate`,
`dataSurfaceUpdate`, `lifecycleUpdate`) derive their field class
server-side from the patch keys: every key is classified admin or
enrolment, unknown keys deny, and a client-supplied `fieldClass`
claim that disagrees denies. An absent claim is accepted for
admin-class patches only. Enrolment-class patches (second gates,
confirmations, reaffirmations, resets, Tasker secret rotation,
bridge/accessibility/notification/content enrolments) are
phone-only: direct owner UI only, nested job/playbook wrappers
deny, checked in the actor pipeline before the owner branch.
`policyUpdate` has no field-class fragmentation; the emergency
toggle is sensitive admin (owner token allowed, scoped denied).
Audit digests record field names only for patch/record/subscription/
policy bodies.

Diagnostics never returns the tsnet `authURL`. `tsnetStatus` is
the single tsnet status tool; `healthy` requires running and a
ready certificate. `diagnosticsBundle` re-runs policy per
component and lists denied or unrequested components in
`omitted[]` with a reason; it is not safe-mode. All diagnostics
output passes the shared redactor (auth URLs, signed-URL
parameters, email/phone, `tskey-`/JWT/bearer credentials,
absolute paths). Settings dialogs use a back stack: Back returns
to the parent settings page, Close exits settings; see
[Settings back navigation](settings-back-navigation.md). The
in-settings Diagnostics page (Settings root, Diagnostics) shows
the same redacted bundle in-process with copy/share.
