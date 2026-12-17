---
title: "Custom apps"
description: "Build editable HTML, CSS and JavaScript apps with Lua or JavaScript backends, independent state, events, native timers and urgent alerts."
permalink: /custom-apps/
nav_order: 3
parent: "Developer manual"
has_children: true
---

# Custom apps

Open **Frecency > Frecency apps**, pick an app and look inside. The screen is HTML, CSS and JavaScript. The bit that wakes up for an event or a timer is Lua or JavaScript. Close the screen and the backend can still handle those events. The same menu lets you create, edit, enable, disable, export and remove apps.

Each app opens in its own Android task, with its title in Recents and its full interface below the system bars. There is no permanent Apps/Close toolbar around the app. Home leaves it available in Recents; Back exits its interface. Reopening the same app reuses its task. Return to **Frecency > Frecency apps** to manage bundles.

These are apps inside Frecency. Android does not install a separate APK or grant them separate Android identities. Every app inherits the Android access granted to Frecency, including its phone commands, files, shell and SDK access. There is no separate app permission screen, command allowlist or manifest approval. Android still enforces the permissions and special access granted to the Frecency package.

## Bundled apps

| App | Behavior |
| --- | --- |
| [Impact response](app-impact-response.md) | Opt-in motion warning, countdown and emergency-contact SMS, with optional GPS, calls and photos. The app owns detection using raw sensor batches. |
| [Travel todo](app-travel-todo.md) | Editable checklist with an opt-in GPS arrival rule and a custom-event input. Follow the [complete tutorial](todo-app-tutorial.md). |
| [SOS and check-ins](app-sos-check-ins.md) | Editable contact plans, preview, explicit arming, cancellation countdown, tracked SMS and periodic location updates. All workflow decisions live in `apps/sos/main.js`; the UI lives beside it. |
| [Voice notes](app-voice-notes.md) | Record, save and replay local audio. Recording begins on a tap and stops when the app is hidden. Saved files belong to this app. |
| [Agenda and alarms](app-agenda.md) | Upcoming calendar entries, next Android alarm and links to Android calendar/alarm apps. Calendar access is optional and requested explicitly. |
| [Device status](app-device-status.md) | Live battery, memory, storage, process CPU history and Android-exposed per-core data. Restricted system counters remain explicit. |

Bundled source installs when absent. The [Impact Response bundle upgrade](app-impact-response.md#read-or-edit-the-detector) can also update the original manifest, backend and UI in place while preserving state. Updates preserve customized bundles. Removing a bundled app records that choice, so reopening Home does not silently reinstall it. Voice notes, Agenda and Device status reuse the complete widget documents as independent apps; their UI polling stops when hidden. SOS uses its backend for deadlines and outgoing effects. Geofences, route capture and the visual automation editor remain native features.

## Files and state

```text
/sdcard/Dikciz/apps/<app-id>/
  app.json
  ui.html
  ui.css
  ui.js
  main.js          # main.lua when language is lua
  state.json
  files/          # recordings and other app-owned data
```

`app.json` declares version 1, ID, title, description, language and events. The optional legacy `commands` array is informational metadata and never restricts access. IDs start with a letter and contain up to 64 letters, digits, underscores or hyphens. `imports` and `exports` are reserved. Example:

```json
{
  "version": 1,
  "id": "example-counter",
  "title": "Event counter",
  "description": "Count custom events without keeping a page open.",
  "language": "javascript",
  "events": ["example.count"]
}
```

Optional `eventSubscriptions` uses the existing [automation subscription format](dikciz-configuration.md#lua-scripts-and-automation), including native source filters and intervals. `events` is shorthand for exact event names with no interval. Optional `locationMonitoring: true` requests a visible location foreground service while timers are pending; it grants no location permission.

Want to take the bundled app apart without touching your own data? Duplicate its bundle and give the copy a new ID in the manifest. Each ID gets its own state and files, separate from anything a Home widget saves. Removing an app deletes its entire public directory. Replacing its bundle preserves state, data and its running or stopped state. Export includes only manifest and source, excluding state, recordings and native execution records. Complete encrypted backups include source, state, recordings/files and installation/timer/run metadata. Restore leaves apps disabled by default and marks imported pending/claimed timers for review. Source-only exports remain useful for sharing an app without private data. See [backup and recovery](backups.md).

Source and manifest edits require no permission approval. UI source changes reload the visible app; state-file writes update its live state. Background source loads fresh for the next invocation. Invalid files and subscriptions report validation errors. Stop and Start control background execution, not permissions.

### On-demand location

An app that needs location only during a background sensor session can set `"locationWhileStreaming": "locationDemand"` in its manifest. This gates its declared `location` subscriptions on an active background sensor stream owned by the same app and a Boolean `locationDemand: true` in its state. Save the flag through `customAppState` or a returned `patchState` action. To release the request, clear the flag or stop the stream. The host also releases it when the last stream expires or fails. Start a new stream and save the flag again after process restart. Android location permissions still apply.

## Backend

JavaScript exports synchronous `onEvent(event)`; Lua exports `on_event(event)`. Both receive immutable `context.state`, `context.scriptId` and Android access context. JavaScript has no DOM, Node.js, fetch or browser timers. Its execution limits are the same as [background scripts](background-javascript.md#background-lifetime-and-limits). Globals are fresh on every call.

```javascript
function onEvent(event) {
    const count = (context.state.count || 0) + 1;
    return {
        status: "Counted",
        result: {count: count},
        actions: [{type: "patchState", values: {count: count}}]
    };
}
```

`result` is an optional JSON object returned to the caller. `patchState` merges fields; `emitEvent` publishes to the ordinary shared event bus. Other returned action types are rejected. Use `context.request({type: ...})` for phone commands using Frecency's granted Android access and inspect the canonical `type: result` or `type: error` reply. Returning `result: {error: {code, message}}` rejects a request with that bounded app-defined error.

App-local `customAppRead`, `customAppState`, `customAppEvent`, `customAppSchedule` and `customAppAlert` bind to the calling app ID. Omitting `appId` selects self; an explicit `appId` can address another app. `customAppRuntime` supplies native wall/elapsed clocks, boot count, invocation ID and access/background observations. Apps can use the same app installation and control commands as other owner code.

## Interface

The [illustrated app workflow](screens.md#apps-and-complete-bundles) shows the manager overflow, Android Recents, file selector, keyboard and recovery dialogs. Tap the app row, including its description, to open it. Use the overflow at the right of the row to edit or manage the bundle.

`ui.html`, `ui.css` and `ui.js` use the existing injected `window.dikciz` bridge and app-local command binding. `selfWidget` exposes this app's state and `storagePath`, ending in `/apps/<id>/files`. Its state patch merges top-level fields into app state, preserving unrelated keys and explicit nulls. Use ordinary DOM listeners and await bridge results. An app can call `customAppEvent` to invoke its own backend while its UI is open. Subscribe to `dikciz-state` for persisted state changes and ordinary event callbacks for subscribed native/custom events.

For a complete working reference, read [Travel todo](todo-app-tutorial.md) and its linked source files.

Tap an app row to open it. Its overflow contains editing, start/stop, export and removal. **Edit bundle** exposes the manifest, HTML, CSS, UI JavaScript and backend source one file at a time. Drafts survive file changes and Android task recreation. Back asks before discarding edits. **Save bundle** checks that the installed source still matches the revision you opened. A conflict keeps your edits available in the editor. **Save as copy** writes them under a new app ID with independent state.

**Import** accepts a bundle from Android Files or an archive path. Review the app name and ID before installing. If the ID already exists, you can keep the original, save a copy under a new ID or replace the reviewed source. Replacement preserves the app's state, files and running or stopped status. New apps start enabled.

Edit state with `customAppState` or the public file. **Start app** and **Disable and stop** control execution. Opening a stopped app starts it. Resume the manager through Android Recents after a permission screen takes the foreground. Hiding or closing an app sends `app.ui.hidden` to its backend. Voice Notes uses that event to stop its recorder and preserve a pending save for reopening.

## App logs

Inside an app, call `customAppLog` with `{level, event, incidentId?, outcome?, detail?}`. The launcher adds the current app's stable ID as `app_id`. Logs use Frecency's shared level, redaction, disk budget and retention. The default retention is seven days. The shared Logs viewer and `scriptLogs` return the app ID with record kind `app`. Use one short event name and diagnostic codes. Keep contact information, message bodies and credentials out of diagnostics.

## Raw sensor batches

For app-defined detection, start a raw session with `sensorStreamStart` and set `deliveryIntervalMilliseconds`. The backend receives `app.sensor.samples` with the page of raw readings and `app.sensor.stopped` with the terminal state and any remaining readings. Only the owning app receives these events. Keep a session ID in app state, check it before acting on an event, and call `sensorStreamStop` on disarm. Handle `lostSamples`, `discardedSamples` and terminal failures before treating the feed as continuous. Apps decide whether a reading qualifies and what action to take. [Impact Response](app-impact-response.md#read-or-edit-the-detector) is a complete example that starts capture on arm, checks each reading, and disarms on loss. See [raw sensor sessions](native-device-control.md#raw-sensor-sessions) for fields and limits.

## Motion monitoring

An app can use `customAppMotion` with `action: "start"`, `monitorId`, `thresholdG` and `durationMilliseconds` to start a one-shot linear-acceleration monitor. It requests 5 ms samples without batching on a dedicated thread, keeps up to two seconds of recent readings in memory, and evaluates the threshold on every delivered sample. Set `thresholdG` from 1 to 12 and `durationMilliseconds` from 1,000 to 7,200,000. The sampling interval is an Android hint. The monitor holds bounded CPU wake time only when the device lacks a wake-up sensor. It releases the sensor and power lease on a hit, stop, expiry, or stalled feed.

The monitor emits `app.motion.hit` with `monitorId`, `values` (three axes in m/s²), `sampledAtMilliseconds` (Unix time) and `deliveryAgeMilliseconds`. `app.motion.stopped` sends `monitorId` and a `reason` of `expired` or `sensor_feed_stalled`. Those two events come from the host. Query `action: "status"` for the latest sample age, observed sample rate and recent peak. The same status is in `motion` on `customAppRead`. Use `action: "stop"` to release the monitor. Only one app can monitor at a time.

## Timers and alerts

`customAppSchedule` schedules a one-shot event with `action: schedule`, `timerId`, `event`, `delayMilliseconds` and optional object `payload`. Delay ranges from 1000 through 604800000 ms. `cancel` selects a timer ID; `cancelAll` selects the app. The host persists timers and owns native wake-up alarms and a visible foreground service. At most 64 timers may be pending across apps; completed history is bounded to 256 records.

Timers are claimed durably before invoking the backend. A handler may reschedule the same ID, which creates a new generation. Pending timers can survive process restart within the same boot. An interrupted claimed timer or a pending timer from another boot becomes `needs_review`; its original effect is not replayed. The host sends `app.resume` with `interrupted: true` for app-defined recovery. Android may delay alarms or reject background starts. Inspect timer state and the latest app run rather than treating scheduling as completed execution.

`customAppAlert` shows an urgent dimmed modal using `action: show`, `episodeId`, `durationMilliseconds`, `title`, `detail`, `cancelLabel` and `cancelEvent`. Duration is 1000 through 3600000 ms. Optional `announcement` and `finalAnnouncement` use `{seconds}`. Only one app can own the urgent alert. The native Cancel button invokes the configured event with the alert identifier in its payload as `episodeId`. Android notification access and an urgent countdown channel are required. Overlay access allows presentation over other apps; otherwise an active Frecency activity can host a dialog. Keyguard, volume, DND and background restrictions remain Android-controlled. `action: close` releases it.

The modal's cancellation button invokes the app's declared cancel event, then closes. Its native host owns window/audio/vibration cleanup. The app must cancel its pending timers and update its own state. The foreground notification's **Pause apps** invokes `app.stopped`, disables affected apps and cancels pending timers/alerts. For concurrent owner cancellation, `customAppEvent` accepts `interruptRunning: true`, which blocks further mutating calls from the current handler except state and cleanup commands, including geofence deletion. Already submitted effects cannot be recalled.

## Remote and assistant access

HTTP, WebSocket and MCP expose the same nine commands: `customAppsList`, `customAppRead`, `customAppInstall`, `customAppControl`, `customAppEvent`, `customAppState`, `customAppSchedule`, `customAppAlert` and `customAppRuntime`. Discover exact fields in the [command reference](command-reference.md). Install/import requires `confirm: true` and starts a new app enabled. Replacing preserves the app's enabled state and saved data. Pass the `sourceRevision` returned by `customAppRead` as `expectedRevision` to reject a stale edit with `custom_app_revision_conflict`. The revision covers the manifest and source files. An empty revision only allows creation. Chat defaults to create-only when the field is omitted. Existing direct clients that omit the field retain unconditional replacement. Start needs no confirmation; removal retains its destructive-action confirmation. Archives use `.dikciz-app.zip`, exactly five manifest/source entries, no directory entries, no traversal and a 2 MiB compressed-file ceiling. Each source is bounded to 256 KiB; state to 128 KiB and depth 16. At most 64 apps are installed.

These APIs accept full owner authority or explicit command/action grants. Existing named read grants do not gain execution access. App installation, enabling and event invocation can execute code with Frecency Android access; those grants are not a code sandbox. See the [complete grant table](token-permissions.md). Read-only chat sees only list, read and runtime; the trusted executor rejects hidden mutations even when called directly. Read-only SOS preview also passes its read-only restriction into app command execution and rejects returned actions. Listing or reading records does not invoke source code. `customAppControl: open` reports a request, while `customAppRead.uiVisible` and `snapshot` report observed presentation.

The legacy `sosPlanSave`, `sosPreview`, `sosControl` and `sosStatus` commands delegate to the bundled SOS app. Existing saved plans migrate once into its public state. Active pre-migration runs become `needs_review`, with no automatic outgoing messages. See [SOS setup and outcomes](safety-and-journeys.md).
