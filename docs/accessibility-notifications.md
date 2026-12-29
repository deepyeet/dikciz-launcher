---
title: "Privileged bridges"
description: "Accessibility second gate, notification listener triage and the Shizuku shell-uid bridge: phone-only gates, dormant grants and honest outcomes."
permalink: /accessibility-notifications/
nav_order: 15
parent: "Remote control"
---

# Privileged bridges

Three privileged surfaces, each **off by default** and each
behind a second, phone-only gate in Settings > Automation >
Accessibility, notifications & Shizuku, on top of whatever
Android itself requires:

1. **Accessibility automation** — the accessibility service is
   declared, but Android enablement alone is not enough:
   remote/script actors also need the phone-only second gate.
2. **Notification listener** — the listener service is declared,
   with the same second gate plus a per-app notification
   policy (metadata by default).

3. **Shizuku shell bridge** (0.93.0) — pure shell-uid (ADB)
   access revived at the owner's direction, without the T7
   typed facade or per-target enrolment (removed in 0.52.0 and
   not returning). It is the `shell` command with
   `backend=shizuku`, plus force-stop preference when ready.

Shizuku specifics: the dock Shizuku tile (add it via the dock
editor or `chromeSet` toggle `shizuku`) shows live state —
not installed, not running, permission required, ready, or
disabled — tap toggles the phone-only owner gate (the kill
switch, independent of MCP; enabling also fires the Shizuku
grant prompt when needed), long-press opens the Shizuku
manager. Turning the gate on from the tile first asks "Turn on
Shizuku?", and its button needs a finger on the screen;
TalkBack, a keyboard and automation are refused with a message.
Turning it off does not ask. The Accessibility and
Notifications tiles work the same way. An ADB-started Shizuku dies on reboot and cannot
self-start, so not-running after a reboot is normal and shown
plainly. A root-mode Shizuku server is refused: this bridge is
shell uid 2000 only. Runs are capped at 120 s / 256 KiB and
plainly destructive package/device commands are refused.
`privilegedGet` reports gate, dormant holders and live state.

State (gates and notification policy) is private security-policy
state in `filesDir/control/privileged.json`, never public
config, backup, sync or ordinary undo. Corrupt state fails
closed: all gates disabled, no policy; reset is phone-only.

## Separate phone-only Root gate

Root shell (`shell`, `shellStream`, `shellSessionStart` on the
Root route) and root `appAction(forceStop)` use their own
phone-only gate in `filesDir/control/root-gate.json` — deliberately
not in `privileged.json`, not a `privilegedUpdate` patch key
(`patch.root` is refused), and not a dock tile. It is off by
default (*Never on*) with four phases (*Never on*, *On*, *Off, not
checked*, *Damaged*). Turning it on writes *Off, not checked*
before probing `su -c id`, and enabling bumps a dormant-grant
epoch suspending pre-existing shell/force-stop tokens and their
descendants (`root_gate_suspended`) until reaffirmed on the phone.
While Root is off, no shell path, force-stop call or app-menu
open starts `su` (except owner Turn on / Check and fixed-command
cleanup of Frecency's own root process groups). Force-stop picks
one backend (Shizuku or Root) and checks only that gate with no
fall-through. Downgrading below 0.118 is unsupported for root
safety unless Frecency is first removed in Magisk; `root-gate.json`
is untouched by 0.117 and survives downgrade/upgrade intact.

Enabling any gate bumps its dormant-grant epoch: scoped tokens
created before enablement and script/rule holders are suspended
(`privileged_grant_suspended`) until the owner reaffirms each
holder on the phone. A token minted after enablement by a
pre-enablement parent is suspended by lineage too, until the
owner reaffirms the token itself or every pre-enablement
ancestor; unreadable lineage fails closed. The dock
Accessibility and Notifications tiles enable through the same
phone-only path, so their epoch is the present time. Suspension
checks the whole delegation lineage, so wrapping a suspended
holder in a job does not launder it. Grants the owner issues
after enablement are active.
`privilegedGet` (owner-only) lists suspended holders per feature;
reaffirmation is phone-only.

Every mutation of privileged state is a phone-only owner-UI act.
`privilegedUpdate` refuses owner tokens, scoped tokens, scripts
and rules alike; there is no remote authoring path. The phone
Privileged dialog authors gates, notification policy,
important-widget addresses and reaffirmations, with the same
real-touch arming as the Policy and Bridges dialogs.

## Accessibility second gate

The accessibility service (`DikcizAccessibilityAutomationService`)
is declared with window-state/windows/content-changed events,
view-id and interactive-window retrieval, content/gesture/
screenshot capability, and key-event filtering explicitly off.
Android leaves it disabled until the owner enables it in Android
Accessibility settings. Remote and script actors additionally
need the phone-only second gate; a direct owner-UI touch remains
available for recovery. Enabling the second gate suspends
pre-existing holders until reaffirmed, like bridges.

New commands: `accessibilityGesture`
(`gesture=tap|hold|doubleTap|swipe|twoFingerSwipe`) and
`accessibilityGlobalAction`
(`action=back|home|recents|notifications|quickSettings|
lockScreen|takeScreenshot`). `takeScreenshot` triggers the
system screenshot only; no image is returned. Scoped actors are
refused when Frecency is foreground, and the existing presence,
snapshot-expiry, password-redaction, dock/agent-card/hidden-app
and policy-dialog protections apply unchanged. Grants are
explicit selector grants only; `ui.control` does not widen.
Scripts need `commandAccessibilityGesture` /
`commandAccessibilityGlobal` buckets — existing
`commandUiControl` scripts gain nothing.

### Home gestures that lock or open recent apps

A Home gesture the owner set to **Lock screen** or **Recent apps** uses this service directly: it is the owner's finger, so it needs the service on in Android but not the second gate. No command reaches that path, so enabling the service for a gesture gives automation nothing: `accessibilityGesture`, `accessibilityGlobalAction` and the accessibility events keep needing the second gate, and Frecency reports the app in front to automation only with that gate on. Refusals that protect the owner (policy conditions, Frecency's own screens) still see it on the phone.

## Notification dots

Off by default: Settings, Home and grid, **Notification dots**, or `chrome.notificationDots`. Turning the switch on
asks first. Android's notification access is broad: an app that has it can read every notification. For dots
Frecency keeps only which app copy has one, yes or no, in memory. It is never written to a file, a log or a backup,
and turning dots off forgets it at once.

A dot shows at the top right of the icon on Home, the taskbar, Frequent, the app list, folders and categories, and
screen readers add "has notifications". A folder shows one if any app in it has one. Work and personal copies are
apart. Notifications whose channel allows no dot, ongoing notifications and group summaries do not count. HTML
widgets, the hold menu and pickers show no dots. Dots work with Power mode off and not in safe mode.

Dots open nothing for automation. Notification commands, events and data projections keep needing the second gate
below. Frecency's own screen description (`uiDump`, semantic and accessibility snapshots) and its `screenshot`
command leave dots out. A capture of the real display, through Android's accessibility service and its own gate,
sees the screen as you do.

An icon can also be grey because Android has paused the app or work apps are paused; screen readers add "paused".
A Home tile of an app turned off in Android adds "turned off", and activating it offers App info.

## Notification listener and triage

The notification listener service is declared again; Android
leaves it without access until the owner grants listener access
in Android settings, and remote/script actors additionally need
the phone-only second gate (with dormant suspension on enable).
The per-app notification counts that ranking can use, and `frecencyExplain` reads back, are
recorded only while that gate is on (and Power mode with it) and the app is not `hidden`.
Access given for dots alone records nothing.

Notification policy is per-app: `metadata` (default for every
app), `full` (title/text visible), or `hidden` (invisible to
remote actors). On the phone (0.56.0) it is authored as
**Metadata only / Full text / Hidden** plus **Allow reply /
Allow actions / Allow media** toggles in a searchable app
picker with icons (configured apps first) and a per-app
editor — no raw JSON and no package/mode typing.
Important-widget enrolment picks from placed widgets. The default mode cannot be changed away from
metadata; full and hidden are per-app owner opt-ins. Separate
allowlists govern reply, action (dismiss/snooze/action-button)
and media access per package. There is no OTP redaction claim:
metadata-by-default is the protection, and full mode is an
explicit per-app decision. Retention is active notifications
only.

- Events (`notificationPosted`/`notificationRemoved`) are
  metadata-only for every actor — package, category, id, key,
  post time — even for full-mode apps. Hidden apps and a
  disabled gate produce no event. Journal and audit never carry
  title, text or action tokens.
- `notificationsList` projects per policy: full title/text only
  for full-mode apps; action/reply tokens are minted only in an
  authorised list projection, bound to actor, package,
  notification key, action index, title hash, policy epoch and
  purpose, single-use, 60-second TTL. Redeem rechecks gate,
  policy epoch and allowlists; any attempt burns the token.
- `notificationManage` (`action=dismiss|snooze|reply`) requires
  the action/reply allowlist; reply is messaging and needs a
  bound reply token from an authorised list.
- `notificationsImportant` is a read-only importance projection
  (ongoing/category/high-priority ranking, bounded limit, no
  tokens). Placed widgets may call it only from an address the
  owner enrolled in the phone dialog. Since 0.52.0 the bundled
  `notifications-important` widget reads through the consented
  `dataProjection {kind:"notifications"}` surface instead.
  Widgets are denied.
- `mediaSessionsList` shows only media-allowed packages, with
  track metadata only for full-mode apps. `mediaControl`
  (`command=play|pause|playPause|skipNext|skipPrevious|seekTo`)
  requires the media allowlist. Existing `notifications.*` and
  `media.read` bundles do not widen to important/mediaControl;
  both are explicit selector grants, with dedicated script
  buckets (`commandDataRead.notificationsImportant`,
  `commandDataWrite.media`).

Automation rules gain `notificationPosted`/`notificationRemoved`
events and a `notificationManage` dismiss/snooze command (reply
is never a rule action; summarise with `speechSpeak`). Rule
conditions on notifications may test `packageName` or `category`
only — title/text conditions are rejected because events are
metadata-only. The triggering notification key is substituted
at runtime, never embedded in rule source. Rules stay disabled
by default; preview simulates and reports denial without
executing. Saving a rule that uses the new vocabulary requires
notification authority (G1 guard), so pre-existing rule holders
gain nothing silently.

Migration: `privilegedGet` proposes — never applies — unioning
existing automation policies' notification-action and
media-session package lists into the action/media allowlists.
Reply and full-mode migrate empty. The phone dialog can accept
the proposals in one tap.

## Policy integration and errors

Privileged commands and their automation-action twins
(`mediaControl`, `accessibilityGesture`,
`accessibilityGlobalAction`) are policy-evaluable through the
existing pipeline and families (`privilegedWrite`, `dataRead`,
`inputInjection`, `notificationAct`); policy only narrows.
Error codes: `privileged_gate_disabled`,
`privileged_not_enrolled` (important-widget address),
`privileged_grant_suspended`, `privileged_revision_conflict`,
`privileged_state_corrupt`.

## Downgrade

Older builds ignore the private privileged state; gates and
policy simply do not exist there. Re-upgrading finds the
private state intact, epochs included, so dormant suspension
still applies. Rules using notification events/commands are
rejected by older builds.
