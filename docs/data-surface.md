---
title: "Data surface"
description: "Read-only content projections with owner enrolment and per-widget consent, a metadata-only file index over bounded roots, and hysteresis sensor triggers."
permalink: /data-surface/
nav_order: 16
parent: "Remote control"
---

# Data surface

T8 (0.48.0, review fixes 0.48.1) restores a narrow, read-first data surface. Every
part is **off by default** and administered in Settings >
Automation > Data surface. State is private
(`filesDir/control/data-surface.json`, index in
`filesDir/control/file-index.json`), excluded from backup, sync,
undo and public config; corrupt state fails closed to all-off
until a phone-only reset.

## Content providers: enrolment is the second gate

Only `READ_CALENDAR` and `READ_CONTACTS` are re-declared. No
write, SMS, call-log or media permission returns, so provider
writes stay impossible at the Android layer in this build.

Android permission alone enables nothing. Each domain
(`calendar`, `contacts`, `sms`, `callLog`, `media`) also needs
owner enrolment on the phone, separately for reads and writes,
default off. `contentQuery`/`contentWrite`/`contentBatch` check
enrolment before Android permission (`data_not_enrolled`), so an
unenrolled caller cannot probe permission state, and read
enrolment never implies write enrolment. Calendar/contacts
automation observers and contacts search require enrolment plus
permission. `nativeDataStatus` reports `readEnrolled`/
`writeEnrolled` per resource, filtered for scoped callers.

## Data projections and per-widget consent

`dataProjection` serves eight narrow, field-allowlisted kinds;
each kind is its own registry cell, script bucket
(`commandDataRead.projection<Kind>`) and explicit remote grant
(`command.dataProjection.kind.<kind>`). There is no projection
bundle. The `limit` field accepts 1 to 512 so `frecency` can
request the whole launchable pool; every other kind is clamped
to 50 server-side, whatever was requested (0.76.0).

| Kind | Fields | Gate |
| --- | --- | --- |
| `agenda` | title, beginMilliseconds, endMilliseconds, allDay, location (capped) | calendar enrolment + `READ_CALENDAR` |
| `contacts` | displayName, starred, hasPhone (never numbers/emails) | contacts enrolment + `READ_CONTACTS` |
| `frecency` | whole launchable pool ranked by frecency: label/component/package, `category` (first enabled app-group title or null), `dock` predictive-dock flag, `total`/`truncated` (fields v2; no counts/scores; hidden/excluded out) | — |
| `notifications` | policy-filtered important notifications, no action tokens | notification gate/policy |
| `device` | battery, charging, storage, network, power-save | — |
| `clock` | now, time zone, next alarm | — |
| `weather` | Open-Meteo current/hourly/daily for a manually chosen city (`city`, `units` request fields) | — (no location permission) |
| `muse` | state, bridge/install booleans, Muse notification count (null = unknown), Frecency pending policy confirmations | notification gate/policy for the count |

Weather (0.52.0) is fetched natively — widget JavaScript still
has no network. The city is typed into the widget and stored in
widget state; Frecency geocodes it and caches the forecast for
30 minutes, serving the stale copy offline (`stale:true`) with
"Weather data: Open-Meteo" attribution (CC BY 4.0). Unavailable
reasons: `city_not_found`, `network_unavailable`,
`provider_error`. No GPS or location permission is involved.

Agenda/contacts degrade honestly: `state:"unavailable"` with
reason `enrolment_required` or `permission_required` instead of
an error or an empty lie.

Placed HTML widgets get a projection only under **per-widget
consent**: the owner consents one exact widget address for one
kind on the phone, and the consent is bound to the widget's
source hash (HTML/CSS/JS) and the projection fields version.
Editing the source suspends consent until re-consented; copying
or moving the widget creates a new address with no consent.
Bundled widgets (`agenda`, `contacts-quick`, `frecency-apps`,
`device-status`, `clock-alarm`, `notifications-important`,
`weather`, `muse-status`) render only a plain-language hint until consented,
and render through `textContent` only. Blocked reads
(enrolment/permission/notification gate/listener) also surface
a native next-step card on the widget. Calendar/contacts
blocks are fixed in place (0.56.0): the card's **Grant
calendar/contacts permission** (or **Turn on
calendar/contacts**) button enrols and/or shows the Android
runtime prompt directly; if Android has permanently denied
the permission, where a request would silently no-op, the
card states that plainly and deep-links to Frecency's Android
app settings. Notification blocks open the exact settings
screen. The Data surface dialog shows each domain's visible
granted/not-granted state (permanent denial included) and the
same one-tap enrol-plus-permission / app-settings action. Widgets
hold no consent and are denied every projection. Device/clock
projection fields are top-level (`batteryPercent`,
`storageFreeBytes`, `powerSaveMode`, `nextAlarmAtMilliseconds`,
…), not `items[0]`.

Consent is resolved **on the widget**: when a placed widget's
projection read is refused for lack of consent — including the
first load right after the widget is added — the launcher shows
a native card on the widget naming the data in plain words
(for example, “Clock, weather & alarm needs access to the time and
your next alarm”) with **Allow** and **Not now** buttons.
Allow opens an owner confirmation dialog with the kind
prefilled and the widget address bound automatically; one tap
consents through the same phone-only `dataSurfaceUpdate`
owner-UI path as the settings form, and the widget reloads.
The card and the dialog's Allow button arm only on a real
owner touch, so automation, injected gestures and widget
JavaScript cannot consent; there is no MCP consent path.
“Not now” hides the card until the widget reloads or is
re-added. When an upgrade refreshes a placed bundled widget
bundled-to-bundled and the fields version is unchanged, its
consent carries over to the new source hash (0.52.0); a fields
change re-asks. Owner-edited source never refreshes and never
migrates. The Settings > Automation > Data surface form
remains for revoking consent (and as a manual fallback); it
lists placed HTML widgets as a picker with their real H/V
addresses (for example `1H1V-agenda`). Agenda/contacts consent
does not replace domain enrolment or the Android permission.

## File index: bounded roots, metadata only

The file index is off until enabled with explicit roots on the
phone. Roots are bounded subtrees (max 16): whole-storage roots
(`/`, `/sdcard`, `/storage/emulated/0`, …), the Frecency config
tree (`/sdcard/Frecency` in either spelling), protected and
credential paths are refused at enrolment and again at walk
time. The walk is breadth-first with sorted children (depth
≤ 12, visited ≤ 100,000, 30 s budget, `maximumFiles` default
5,000, hard max 20,000); hidden entries, symlinks and
protected/credential children are skipped and counted, and a
canonical child must remain inside its canonical root
(symlink/TOCTOU escapes are pruned). Truncation is reported per
root; if every root fails, the previous index is kept with
updated root reports instead of being replaced by an empty one.

Only metadata is stored — name, relative/absolute path, size,
modified time, extension. File contents are never opened.
Disabling the index deletes the stored index in the same
transaction as the configuration save. Removing a root purges
that root's entries and reports from storage immediately, and
any configuration change (roots, `maximumFiles`, `extensions`,
enable) invalidates the stored index revision: search and
entry read are revision-gated shut until a rebuild against
exactly the current configuration, even if the old
configuration is later restored verbatim. A rebuild rechecks
the configuration under the state lock before saving, so a
disable, root removal or reset landing during the walk wins
and the stale result is discarded.

`searchCollections` lists the `files` collection (and its
searchable entry count) only to the true owner, `files.read.v2`
or the `commandDataRead.filesIndex` script bucket —
`search.read` and the `commandDataRead.searchOwner` bucket do
not learn that it exists or how large it is. Search rides the
existing commands as `collection:"files"` on
`searchQuery`/`searchRead` (literal token-AND substring over
name/relative path; exact name, then prefix, then name
substring, then path substring, then newest). The collection is
its own registry cell: it requires the new `files.read.v2`
bundle (or the `commandDataRead.filesIndex` script bucket).
`search.read`, `files.read` and explicit
`command.searchQuery`/`command.searchRead` grants do **not**
include it, `files.read.v2` does not include owner collections,
and `searchIndex` refuses `files` as reserved — rebuild with
`fileIndexRebuild` (explicit grant only; no bundle).
`fileIndexStatus` reports roots, per-root state/counts/skips,
truncation, entry count, build time and staleness.

## Sensor triggers: hysteresis, coarsened, battery-bounded

Triggers (`light`, `proximity`, `motion`, `step`) are
owner-authored definitions with enter/exit thresholds forming a
hysteresis band (`above`: enter at ≥ enter, exit at ≤ exit with
exit < enter; `below` mirrored; motion/step above-only), a
cooldown (`minimumIntervalMilliseconds`, default 60 s), and
bounded ranges. The first reading establishes the baseline
without an event; transitions inside the cooldown update state
but emit nothing.

Events are `sensorTrigger` with payload
`{triggerId, kind, state, valueBand}` only — the value band is
coarsened (`dark/dim/indoor/bright`, `near/far`,
`still/moving/vigorous`, `steps`); raw readings never leave the
engine, and a trigger-only registration never dispatches or
journals raw `sensor` events. Motion is accelerometer magnitude
deviation from gravity. Light/proximity/motion are
permission-free; step needs `ACTIVITY_RECOGNITION`, which is not
declared, so a step trigger can be defined but honestly never
arms (`activity_recognition_not_declared`).

Battery: trigger sensors register only while at least one
enabled script/rule subscribes to `sensorTrigger` (new
`sensorTriggers` automation capability, so existing `sensors`
policies gain nothing), at slow sampling with batching latency.
A placed widget subscribing to a removed sensor trigger
holds no such grant or consent: it neither arms the sensors
nor receives the events.
No subscriber means no sensor registration and no wakeups;
`sensorTriggerStatus` (new `sensors.read.v2` bundle, a superset
of `sensors.read`) reports present/permission-free/armed,
unavailable reason, state and last band per trigger. Authoring
a visual rule on `sensorTrigger` remotely additionally requires
`sensors.read.v2`.

## Administration and grants (G1)

`dataSurfaceGet`/`dataSurfaceUpdate` are owner-only and
non-delegable; explicit grants and the inert
`commandDataSurfaceAdmin` script bucket grant nothing.
Enrolments, widget consents, file-index enable/roots and reset
are phone-only owner-UI acts — the owner token is refused. The
owner token may author only sensor-trigger definitions and
file-index `maximumFiles`/`extensions`. Patches support
`expectedRevision` compare-and-swap; consent source hashes are
captured server-side from the current widget, never supplied by
the caller. Updates are transactional: the read, the CAS
check, patch application and the save (including index
purge/clear) happen under one lock, so concurrent updates
serialise instead of losing changes; reset saves the all-off
state and destroys the index atomically. The phone dialog
sends the revision it rendered as `expectedRevision`, so a
stale full-list patch conflicts instead of clobbering.
Calendar/contacts observers recheck enrolment and Android
permission at every dispatch, not only at registration, so
unenrolling stops observer events immediately.

New bundles are new IDs only: `files.read.v2` and
`sensors.read.v2`. Projections and `fileIndexRebuild` are
explicit-grant only. Existing bundles, script buckets and
`BASE_TOOLS` gain nothing. Tool count 302 → 308; merged
permissions 25 → 27 (`READ_CALENDAR`, `READ_CONTACTS`).
Downgrade: older builds ignore the private state and do not
declare the permissions; re-upgrade finds enrolments intact.

Muse projection (0.57.0): counts and booleans only, never
notification text. `museNotificationsPending` is null when
the count cannot be known (gate off, listener disconnected,
Muse hidden from the actor, policy hides it) — never a fake
zero. `approvalsPending` counts Frecency's own pending owner
policy confirmations; Muse's in-app approvals are visible
only as Muse notifications. The bundled `muse-status` widget
taps through `appAction launch`, not `museOpen` (whose cells
stay widget-denied).
