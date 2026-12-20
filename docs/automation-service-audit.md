---
title: "Automation service audit"
description: "Audit of DikcizAutomationService event sources against the bundled widgets, the event journal and the alarm receiver, with keep and simplify verdicts."
permalink: /automation-service-audit/
nav_order: 3
parent: "Source development"
---

# Automation service audit

Audit of `DikcizAutomationService` at 0.104.0 (2026-12-20), done
before any simplification is attempted. Nothing was deleted or
changed for this audit; every verdict below is a recommendation
for a separate, owner-approved change. The file is 1,732 lines
in total, including the `DikcizAutomationAlarmReceiver` at its
end (from line 1692).

## What the service is for

`DikcizAutomationService` is a foreground service
(`dataSync|specialUse`, not exported) that registers Android
event sources and republishes them on the automation event bus,
where placed HTML widgets with matching `eventSubscriptions`
receive them while rendered and the
[event journal](event-replay.md) records what was dispatched.

It runs only when the saved configuration requires it:
`HomeConfiguration.requiresBackgroundAutomationService()` is true
when at least one enabled placed HTML widget subscribes to a
non-`custom` event. Custom events are delivered in-process and
never start it. The starter home subscribes `quick-apps` and
`frecency-apps` to `packageChanged`, so a fresh install does run
the service; removing those subscriptions (and adding no others)
stops it. `DikcizHomeActivity.syncAutomationService` starts and
stops it as configuration changes, and the service re-reads
configuration itself through `FileObserver`s on the configuration
directories, so edits made outside the launcher UI reconfigure
the registered sources without an Activity round-trip.

Each source registers independently inside `configureSources`:
one revoked permission or dead binder disables that source only,
never the service or the launcher hosting it. That isolation is
the service's main structural virtue and any refactor must keep
it.

## Event sources the service produces

The service produces 17 of the 27 `DikcizAutomationEventType`
values: it is the sole producer of 16 of them and one of two
producers of `packageChanged` (the other is the Home Activity's
package receiver; see the journal section). Registration is
subscription-gated per type (a source with no subscriber is not
registered), with the one exception noted for `packageChanged`.

| Event | Android mechanism | Extra gate |
| --- | --- | --- |
| `battery`, `charging` | `ACTION_BATTERY_CHANGED` receiver | none |
| `time` | `ACTION_TIME_TICK` / `TIME_CHANGED` / `TIMEZONE_CHANGED` | none |
| `powerSaveMode` | `ACTION_POWER_SAVE_MODE_CHANGED` + initial emit | none |
| `deviceIdleMode` | `ACTION_DEVICE_IDLE_MODE_CHANGED` + initial emit | none |
| `ringerMode` | `RINGER_MODE_CHANGED_ACTION` + initial emit | none |
| `interruptionFilter` | interruption-filter and policy-access broadcasts + initial emit | notification-policy access rechecked per broadcast; the receiver registers before access exists so the grant itself reports the current filter |
| `screen` | `ACTION_SCREEN_ON` / `SCREEN_OFF` | none |
| `userPresent` | `ACTION_USER_PRESENT` | none |
| `nightMode`, `deviceConfiguration` | `onConfigurationChanged` + initial emit at configure time | none |
| `packageChanged` | `ACTION_PACKAGE_ADDED/CHANGED/REMOVED/REPLACED` with `package` scheme | **always registered while the service runs**, not subscription-gated (journal-always, below); `DikcizHomeActivity` registers a second receiver for the same four actions while it exists, and `DikcizChangeFeed` dedupes the two paths |
| `connectivity` | `registerDefaultNetworkCallback` | `ACCESS_NETWORK_STATE` |
| `thermalStatus` | `PowerManager` thermal listener (API 29+) + initial emit | none |
| `calendarEvent` | `ContentObserver` on `CalendarContract`, reconciled against hashed signatures (256-record cap) | `READ_CALENDAR` **and** data-surface enrolment, rechecked at every dispatch |
| `contactsChanged` | `ContentObserver` on contacts | `READ_CONTACTS` **and** data-surface enrolment, rechecked at every dispatch |
| `alarm` | shared deadline driven by a foreground `Handler` timer and a wakeup `AlarmManager` alarm (`setAndAllowWhileIdle`, `ELAPSED_REALTIME_WAKEUP`) | minimum `alarmIntervalMilliseconds` across `alarm` subscriptions |

The remaining 10 types do not come from this service:
`notificationPosted`/`notificationRemoved` from the notification
listener, `accessibilityWindow`/`accessibilityServiceState` from
the accessibility service, `custom` from in-process dispatch,
and `configChanged`, `appLaunched`, `agentCardPosted`,
`agentCardAction` and `profileChanged` from the change feed at
the moment the action happens. Deleting or shrinking the service
therefore cannot remove those, and they need no foreground
service.

## Against the 12 bundled widgets

None of the 12 bundled widget packages (`agenda`, `clock-alarm`,
`command-deck`, `contacts-quick`, `device-status`,
`frecency-apps`, `home-dashboard`, `muse-status`,
`notifications-important`, `quick-apps`, `quick-note`,
`weather`) registers an `onEvent` listener in its script. Ten
refresh on their own `setInterval` timers, five also on
`visibilitychange`, and the data widgets pull consented
projections when they render. The only bundled event
subscriptions in the tree are the two starter-home
`packageChanged` entries above.

So no bundled widget consumes any service source directly —
not even `packageChanged`: neither `quick-apps` nor
`frecency-apps` registers an `onEvent`/`frecency-event`
listener. App-list refresh on package change does not flow
through those subscriptions; it is driven by the Home
Activity's package receiver (catalogue invalidation, icon
eviction, dock refresh) plus the widgets' own refresh paths
(`frecency-apps` on its timer and visibility changes,
`quick-apps` loading the catalogue when it becomes ready).
The starter subscriptions' real effect is indirect: they keep
the foreground service — and thus background journaling of
`packageChanged` when the Home Activity is destroyed, and
every other subscribed source — alive on a fresh install.
That keep-alive role, not list refresh, is what a decision to
drop the starter subscriptions would actually trade away.
Every source otherwise exists for owner-written widgets and
remote clients reading the journal. That is the documented
product surface (widgets subscribe to battery, screen,
connectivity, calendar, contacts, alarms and more), not dead
code: saved configurations in the wild may subscribe to any of
them, and removing a type would silently drop those
subscriptions on load. Any removal is a deprecation decision
with a subscription-drop warning, like the 0.53/0.97 removals,
not a cleanup.

## Against the event journal

The journal appends events the bus actually dispatched, bounded
by count, bytes and retention, with known content fields
stripped before journaling. Six types are journal-always
metadata (`configChanged`, `packageChanged`, `appLaunched`,
`agentCardPosted`, `agentCardAction`, `profileChanged`): a named
consumer can rely on them without any widget subscribing. Five
of the six are produced in-process at action time. The sixth,
`packageChanged`, has two producers, both calling
`DikcizChangeFeed.packageChanged` for the same four package
actions: this service's package receiver, always registered
**while the service runs**, and
`DikcizHomeActivity.appGroupPackageReceiver`, registered in
`onCreate` and unregistered in `onDestroy`. `DikcizChangeFeed`
dedupes the two paths (2-second window per change and
package), so a broadcast both receivers hear is journaled
once. `packageChanged` is therefore journaled whenever the
Home Activity exists **or** the service runs — including on a
home with no event subscriptions at all, as long as the
Activity has not been destroyed. It stops only when both are
gone: the Activity destroyed and no non-custom subscription
keeping the service up (or the process dead). That narrower
both-gone gap is the audit's one real finding: either the
journal-always promise for `packageChanged` should be
documented as conditional on the Activity existing or the
service running, or package listening should be decoupled
from both (which would keep a foreground service alive on
every install, a visible cost, to cover the case where the
launcher itself is not running). On the starter home the
`packageChanged` subscriptions already keep the service up,
so the both-gone case does not arise there. This audit
recommends documenting the condition first and letting the
owner decide whether the always-on cost is worth closing the
both-gone gap; it does not change the behavior.

For non-journal-always types the journal is honest by
construction: an event is recorded only if a configured source
dispatched it, and reading the journal never activates a source.

## The alarm receiver

`DikcizAutomationAlarmReceiver` is a non-exported manifest
receiver whose only job is to restart the service with
`ACTION_ALARM` when the wakeup alarm fires after process death;
the service then delivers the `alarm` event with
`alarmRecovery` set and re-arms. While the process lives, the
foreground timer and the wakeup alarm share one deadline in
`deliverAlarm`, so the two paths cannot double-deliver or burst
catch-up events. The receiver is small, single-purpose and the
only recovery path for `alarm` subscriptions across process
death. Keep it as is.

## Verdicts

Keep, unchanged:

- The service itself and its per-source registration isolation.
  It is the sole producer of 16 event types and co-producer
  (with the Home Activity receiver, deduped in the change
  feed) of `packageChanged`; its subscription gating means an
  unused source costs nothing.
- The package receiver's always-register rule while the service
  runs, and the starter `packageChanged` subscriptions that keep
  the foreground service alive on a fresh install — which is
  what keeps `packageChanged` journaled in the background when
  the Home Activity is destroyed. Their value is that
  keep-alive, not app-list refresh, which neither subscribing
  widget listens for.
- The calendar/contacts double gate (Android permission plus
  data-surface enrolment, rechecked at dispatch). Neither alone
  enables an observer.
- The dual foreground-timer/wakeup-alarm deadline and the alarm
  receiver recovery path.
- The configuration `FileObserver` reload, which is what makes
  external config edits take effect without the Activity.

Candidate-simplify, only as separate owner-approved changes:

- Document (or decouple) the conditional journal-always
  `packageChanged` feed described above: journaled while the
  Home Activity exists or the service runs, silent only when
  both are gone. This is a contract wording fix first, a
  behavior change only if the owner wants the always-on
  foreground service to close that both-gone gap.
- Calendar reconciliation is the most complex source (signature
  map, 256-record cap, per-event payloads) while contacts is a
  bare change ping, because the agenda projection is pull-based
  and the event payload is the rich part. If owner widgets turn
  out to re-pull on a ping anyway, aligning calendar to a
  metadata ping would delete the reconciliation machinery — but
  that changes the `calendarEvent` payload contract, so it needs
  evidence of non-use, not speculation.
- `nightMode`/`deviceConfiguration` initial emits at every
  reconfigure can repeat values a widget already has; coalescing
  keys already bound the damage. Leave unless a widget shows a
  real problem.
- Sources with no bundled consumer (all of them, including
  `packageChanged`, whose starter subscriptions are a
  foreground-service keep-alive rather than a widget data
  path) should be reviewed against actual owner
  configurations before any deprecation; this audit found no
  evidence they are unused, only that the bundled widgets do
  not use them.

No source was found that is registered unconditionally without
a journal or starter-home reason, and no source bypasses its
permission or enrolment gate. Exactly one event type,
`packageChanged`, is produced by two paths — the service
receiver and the Home Activity receiver — and they are
complementary, not competing: the change feed dedupes them
into a single journal entry, and each covers the other's
absence (Activity destroyed, or service stopped for lack of
subscriptions). The service is large because it is 17
small adapters with failure isolation, not because it carries
removed-feature weight.
