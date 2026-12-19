---
title: "Frecency scripting tutorial"
description: "Connect HTML widgets through custom events, persistent state and typed actions in runnable examples. There is no background script runtime."
permalink: /scripting-tutorial/
nav_order: 5
parent: "Developer manual"
---

# Frecency scripting tutorial

You're going to push a button on Home and see a widget change. Keep the [JavaScript API](javascript-api.md) and [typed action table](typed-actions.md) handy for method names and fields. The [developer manual](developer-manual.md) explains the runtime model.

HTML widgets draw and handle visible interaction. There is no built-in background script runtime (the Lua/JavaScript automation runtime was removed in 0.97.0; other apps do event automation better): a widget receives events only while rendered, and background work belongs in an external app (Tasker, Termux) or a remote client reading the event journal. Widgets, remote clients and Android event sources share the same event bus, page and widget addresses, typed-action executor, Android access state, and logs.

Here's the whole trip from tap to screen update:

```text
HTML button -> custom event -> subscribed rendered widget -> saved widget state -> HTML update
```

The same shape works for battery, notifications, calendar changes, media sessions, Android accessibility events, and the other native event sources listed below. Look up file fields in the [configuration guide](configuration.md) and wire formats in [automation control](automation-control.md).

## Start with the right pieces

Install Frecency, make it your Android Home app, and grant shared-storage access. The first run creates `/sdcard/Frecency/`, which holds every page, widget, package, state file, and log.

Use the native launcher for the visible parts:

1. Add an **HTML widget** from **Add to this page** when you need a visible control or display.
2. Open **Settings**, then **Automation**, then **Set up full device access** before using an Android source or action that needs owner approval.

## Use stable page and widget addresses

A page has a human-readable address such as `1H1V`. A widget address joins that page and the widget ID:

```text
1H1V-command-deck
2H1V-weather-card
```

Use a full address only when talking to another widget. An HTML widget should use `selfWidget` for itself so moving it to another page does not break its code.

```javascript
console.log(selfWidget.id);       // command-deck
console.log(selfWidget.page);     // 1H1V
console.log(selfWidget.address);  // 1H1V-command-deck
console.log(selfWidget.cell);     // { column, row, columnSpan, rowSpan }
```

Use `dikciz.pages()` to inspect the current page map. It exposes page IDs, addresses, and the `home` alias. Use `await dikciz.home()` or `await dikciz.widget(address)` after a configuration change when you need a fresh saved record.

```javascript
const pages = dikciz.pages();
const home = pages.home;
const target = await dikciz.widget("2H1V-weather-card");
```

Do not save pixel coordinates. `cell` is the persistent grid rectangle. Screen bounds change with rotation, density, and the current device.


## Know what talks to what

Every native event and custom event has the same envelope:

```json
{
  "type": "notificationPosted",
  "source": "notification-listener",
  "timestampMilliseconds": 0,
  "coalescingKey": "optional-key",
  "payload": {}
}
```

`type` selects the event. `payload` carries the event-specific data. An HTML widget receives the record through `frecency.onEvent(...)` and the browser `frecency-event` event, only while rendered. WebSocket clients can observe the same records, and the durable event journal preserves bounded replay for remote consumers.

## Subscribe to events

Each HTML widget `eventSubscriptions` entry has this shape:

```json
{
  "event": "battery",
  "minimumIntervalMilliseconds": 60000,
  "coalescingKey": "battery-card"
}
```

`minimumIntervalMilliseconds` is a per-subscription delivery floor. It prevents that one subscriber from receiving the same source too often. `coalescingKey` is optional and helps make repeated work identifiable. It is not a global throttle. Android still requires the relevant permission or special access for a source; content fields (notification/calendar title and text) never reach placed widgets, only metadata.

### Every built-in event

| Event | Notes |
| --- | --- |
| `time` | Current time source. |
| `battery` | Battery level and status changes. |
| `charging` | Charging state changes. |
| `powerSaveMode` | Power Saver changes. |
| `deviceIdleMode` | Device idle changes. |
| `nightMode` | System night-mode changes. |
| `deviceConfiguration` | Device configuration changes, including font scale. |
| `packageChanged` | Installed package metadata changes. |
| `ringerMode` | Ringer-mode changes. |
| `interruptionFilter` | Do Not Disturb interruption-filter changes. |
| `connectivity` | Network state changes. |
| `thermalStatus` | Thermal-status changes. |
| `screen` | Screen on and off changes. |
| `userPresent` | Android reports that the user is present. |
| `alarm` | Requires `alarmIntervalMilliseconds`. |
| `calendarEvent` | Calendar event metadata; content fields are stripped for widgets. |
| `contactsChanged` | Contacts change notification. |
| `notificationPosted` | Optional `packages` filter; content fields are stripped for widgets. |
| `notificationRemoved` | Optional `packages` filter. |
| `accessibilityWindow` | Requires the owner to enable Frecency in Android Accessibility settings. |
| `accessibilityServiceState` | Reports `connected`, `interrupted`, or `disconnected`. |
| `configChanged`, `appLaunched`, `agentCardPosted`, `agentCardAction`, `profileChanged` | Journal-always change-feed metadata. |

Any other valid event name is a custom event. It must start with a letter, be 1 through 128 characters, and use only letters, digits, `.`, `_`, `:`, or `-`.

## Build a complete custom-event workflow

This example makes an HTML button publish a custom event that a subscribed widget displays and acknowledges. It proves the full pipe without relying on a device sensor or third-party app.

Use **Add to this page**, choose **Empty HTML widget**, then long press its top move handle and choose **Edit**. Set its HTML to:

```html
<main>
  <button id="ping">Run event pipeline</button>
  <output id="status">Waiting</output>
</main>
```

Set its CSS to:

```css
main { display: grid; gap: 12px; padding: 16px; font: 16px system-ui; }
button { min-height: 48px; }
```

Add this `eventSubscriptions` field to the widget's JSON record:

```json
[
  {
    "event": "example.pipeline.done",
    "minimumIntervalMilliseconds": 0
  }
]
```

Set the widget's JavaScript to:

```javascript
const status = document.querySelector("#status");

function show(message) {
    status.textContent = message;
}

window.addEventListener("frecency-ready", () => {
    show(selfWidget.state.message || "Ready");

    frecency.onEvent(async event => {
        if (event.type !== "example.pipeline.done") return;
        show(event.payload.message);
        await selfWidget.patchState({ message: event.payload.message });
    });

    document.querySelector("#ping").addEventListener("click", async () => {
        show("Sending event...");
        try {
            await dikciz.emitEvent("example.pipeline.done", {
                message: "The pipeline ran"
            });
        } catch (error) {
            show(`Event failed: ${error.message}`);
        }
    });
});
```

`frecency-ready` means the native message channel is connected. `frecency.onEvent` handles a subscribed native or custom event while this widget is rendered. The saved state acknowledgement survives a re-render and can be read remotely through `widgetGet`. A remote client can publish the same event through MCP `frecency_automation_dispatch` with an `emitEvent` action and a valid `sourceWidgetAddress`; publication is asynchronous, so an `executed` outcome does not prove the receiver ran.

## Read and change widget state

Use saved state for data that must survive page changes, a renderer restart, or a phone restart.

```javascript
const current = selfWidget.state;
await selfWidget.patchState({ refreshedAt: Date.now() });
```

`selfWidget.patchState(values)` persists a replacement state for the current widget. The current rendered document receives `frecency-state`. It stays alive. JSON state patches preserve null as a stored value, including nested objects and arrays; null does not remove a key.

Another widget's saved state:

```javascript
const result = await dikciz.patchWidgetState(
    "2H1V-weather-card",
    { temperature: "18 C", updatedAt: Date.now() },
);

console.log(result.actions[0].outcome);
```

The target does not need to be rendered for a saved-state update. If it is on the selected page, it receives `frecency-state` immediately. Otherwise it sees the saved state when its page renders.

`patchDom` changes a selected, rendered HTML target immediately. It does not save source or state. Use it for a transient visible value, and saved state as well when the value must survive a render. A target on another page reports `target_not_rendered`.

## HTML bridge reference

The native bridge creates `window.frecency`, `window.selfWidget`, and a `frecency-ready` event. Start bridge work from that event. Do not call the transport-only `receiveEvent` or `receiveState` functions yourself.

`selfWidget.visible` reports whether the owning WebView is visible in the launcher window. Listen for `frecency-visibility` and inspect `event.detail.visible` to start or stop foreground polling. A preloaded neighboring page can receive `frecency-ready` while invisible; readiness alone does not mean the user opened the page.

Long press the HTML content, background or top handle for whole-widget controls. Edit opens the complete HTML, CSS, JavaScript and state; Delete removes the WebView and its owned files. To change one section, edit the document source while preserving its siblings. DOM sections and `data-*` attributes do not create native preset objects or independent native Edit/Delete menus.

| API | Use it for |
| --- | --- |
| `dikciz.request(document, options)` | Return the complete canonical command response, including error and permission metadata. `options.responseTimeoutMilliseconds` defaults to at least 60 seconds or the command timeout or duration plus five seconds; zero disables the response timer. A response timeout does not cancel dispatched work. |
| `frecency.command(type, fields, options)` | Run one launcher command and receive its result or rejected promise. Errors retain permission recovery and the raw response. Response timeout options match `dikciz.request`. Examples: `diagnostics`, `automationStatus`, `homeGet`, `widgetGet`, `accessibilitySnapshot`, `shell`, and `intent`. The full command list is in [Automation control](automation-control.md). |
| `frecency.dispatch({ actions })` | Run one non-empty array of typed actions. Read `result.actions` for each outcome. |
| `dikciz.emitEvent(name, payload, coalescingKey)` | Emit one custom event. This is shorthand for a one-action dispatch. |
| `frecency.onEvent(listener)` | Receive matching configured events while the widget renders. It returns an unsubscribe function. |
| `dikciz.fitContent()` | Ask the native frame to remeasure a `heightMode: "content"` widget. It never expands past the assigned grid cells. |
| `dikciz.pages()` | Read the current page map by ID, address, and `home`. |
| `dikciz.home()` | Read the current saved home document. |
| `dikciz.widget(address)` | Read one current saved widget record. |
| `dikciz.patchWidget(address, values)` | Persist a full allowed widget-field patch. HTML widgets accept `title`, `html`, `css`, `javascript`, `state`, `itemStates`, and `eventSubscriptions`. Subscription patches replace the array; read existing entries through `selfWidget.get()` first. Replacing source can destroy the calling WebView. |
| `dikciz.patchWidgetState(address, values)` | Persist only another HTML widget's `state`. |
| `dikciz.patchDom(address, selector, values)` | Change a rendered HTML target without saving it. |
| `selfWidget.get()` | Read this widget's current saved record. |
| `selfWidget.patch(values)` | Persist an allowed patch to this widget. |
| `selfWidget.patchState(values)` | Persist this widget's state and receive `frecency-state`. |
| `selfWidget.patchDom(selector, values)` | Change a selected, rendered element inside this widget. |
| `selfWidget.itemFor(element)`, `selfWidget.item(id)` | Resolve a card instance with independent state and an owned storage directory. |
| `item.getState()`, `item.patchState(values)` | Read or replace one card's state while preserving its siblings. `item.state` reads the current live value. |
| `item.readFile(name, options)`, `item.writeFile(name, dataBase64, options)` | Use file commands inside the instance directory. File contents use base64; `state.json` is reserved for `patchState`. |

Wrapper state lives in `pages/<page-id>/widgets/<webview-id>/state.json`. Card state lives in that directory's `items/<instance-id>/state.json`. Use a stable `data-dikciz-item-id` on each authored card and scope DOM queries to its root. When authoring or copying a section, give its state namespace a distinct ID. Separate WebView instances already have separate owning directories. For example, inside a `frecency-ready` handler:

```javascript
const root = document.querySelector("[data-dikciz-item-id]");
const item = selfWidget.itemFor(root);
const previous = await item.getState();
await item.patchState({...previous, text:"Saved for this instance"});
```

`selfWidget.itemStates` is the current map of card states. `dikciz-item-state` delivers its replacement without recreating the document. Wrapper state continues to use `selfWidget.state` and `frecency-state`. A source edit that removes a namespace marker and state entry removes its owned files on save. Native Delete removes the entire WebView. Removing the wrapper removes all its owned instance files. Do not use a shared library directory for live state.

The browser also receives these events:

| Event | Meaning |
| --- | --- |
| `frecency-ready` | The native bridge is ready. |
| `frecency-visibility` | Native page/window visibility changed; `event.detail.visible` is a Boolean. |
| `frecency-state` | This widget's saved state was replaced. Read `event.detail`. |
| `frecency-event` | A matching native or custom automation event arrived. Read `event.detail`. |


## Dispatch device and launcher actions

HTML widgets and remote clients dispatch typed actions through the same executor; the [typed action reference](typed-actions.md) lists every action's fields and constraints. Android access checks still apply.

| Action | What it does |
| --- | --- |
| `selectPage` | Select a page by `pageId`. |
| `patchWidget` | Persist allowed HTML widget fields or state by full widget address. |
| `patchState` | Persist the source widget's state. |
| `patchDom` | Change a currently rendered HTML target without saving it. |
| `launchApp` | Open a flattened Android component. |
| `appAction` | Launch, open app info, uninstall, or force stop a component. |
| `postNotification` | Post an Android notification. |
| `sendSms` | Send an SMS when Android grants `SEND_SMS`. |
| `explicitIntent` | Send an explicit Android activity or broadcast intent. |
| `emitEvent` | Publish a custom event with a JSON payload. |
| `mediaControl` | Control an allowed media session. |
| `setMediaVolume` | Set integer `levelPercent` from 0 through 100. |
| `notificationControl` | Invoke a supported notification action token. |
| `lockDevice` | Lock the screen after the owner enables Frecency Device Administration. |
| `accessibilityAction` | Act on a fresh bounded Accessibility snapshot node. |
| `accessibilityGesture` | Send a [screen gesture](automation-control.md#cross-app-android-ui) tied to a fresh Accessibility snapshot. |
| `accessibilityGlobalAction` | Ask Accessibility to perform back, home, recents, notifications, quick settings, lock screen, or screenshot. |

App and activity launch actions use the [shared foreground verification contract](automation-control.md). `launched` means the target package was observed as the active visible window. Missing Accessibility returns `launch_unverified`; a target that never appears returns `launch_not_observed`. A locked device returns `device_locked`.

For cross-app actions, first obtain a fresh `accessibilitySnapshot`. Its `snapshotId` expires after five seconds. Frecency rechecks the active window and rejects an expired or changed snapshot instead of acting on stale UI.

Live shell streaming requires WebSocket, MCP or HTTP. HTML command calls have no stream delivery channel.

## Trigger work and diagnose failures

Normal ways to start a workflow:

1. Dispatch an action from an HTML button.
2. Emit a custom event from HTML, WebSocket, or MCP.
3. Subscribe a rendered widget to an Android source such as battery, notification, or Accessibility.
4. Read the event journal from a remote client for durable background handling.

When a result surprises you, check **Settings > Diagnostics > Automation debugger** (retained event/command traces) and the logs first. Common outcomes:

| Outcome | Meaning and next step |
| --- | --- |
| `rate_limited` | The event arrived inside the subscription's `minimumIntervalMilliseconds` and was dropped. |
| `android_permission_denied` | Open **Settings**, then **Automation**, then grant the Android access. |
| `device_admin_inactive` | Enable Frecency Device Administration before `lockDevice`. |
| `accessibility_not_enabled` | Enable Frecency cross-app automation in Android Accessibility settings. |
| `root_unavailable` | The device did not grant `su`. Root-only work did not run as the app user. |
| `target_not_rendered` | `patchDom` targeted a widget that is not currently rendered. Use saved state or select the page first. |

Finish every workflow by checking the visible widget result or Android effect, the automation history trace, and the saved files under `/sdcard/Frecency/` when your flow persists state.
