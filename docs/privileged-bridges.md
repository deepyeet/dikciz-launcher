---
title: "Privileged bridges"
description: "Shizuku allowlisted facade, accessibility second gate, notification listener triage: enrolment, caps, confirmations, dormant grants and honest outcomes."
permalink: /privileged-bridges/
nav_order: 15
parent: "Remote control"
---

# Privileged bridges

T7 adds three privileged surfaces, each **off by default** and
each behind a second, phone-only gate in Settings > Automation >
Privileged, on top of whatever Android itself requires:

1. **Shizuku facade** — an allowlisted subset of shell-identity
   operations. There is no generic shell, no arbitrary binder
   call and no free-form settings write.
2. **Accessibility automation** — the accessibility service is
   declared again, but Android enablement alone is not enough:
   remote/script actors also need the phone-only second gate.
3. **Notification listener** — the listener service is declared
   again, with the same second gate plus a per-app notification
   policy (metadata by default).

State (gates, enrolments, caps, notification policy,
confirmations, privileged undo) is private security-policy state
in `filesDir/control/privileged.json`, never public config,
backup, sync or ordinary undo. Corrupt state fails closed: all
gates disabled, no enrolments, no policy; reset is phone-only.

Enabling any gate bumps its dormant-grant epoch: scoped tokens
created before enablement and script/rule holders are suspended
(`privileged_grant_suspended`) until the owner reaffirms each
holder on the phone. Suspension checks the whole delegation
lineage, so wrapping a suspended holder in a job or playbook
does not launder it. Grants issued after enablement are active.
`privilegedGet` (owner-only) lists suspended holders per feature;
reaffirmation is phone-only.

Every mutation of privileged state is a phone-only owner-UI act.
`privilegedUpdate` refuses owner tokens, scoped tokens, scripts
and rules alike; there is no remote authoring path. The phone
Privileged dialog authors gates, enrolments, caps, notification
policy, important-widget addresses, confirmation approvals and
reaffirmations, with the same real-touch arming as the Policy
and Bridges dialogs.

## Shizuku facade

Requirements: the Shizuku app installed and running (shell mode
via ADB/wireless debugging, or root mode — see below), the owner
grants Frecency Shizuku permission from the phone dialog
(Shizuku shows its own prompt), and the owner enables the
Shizuku gate. `shizukuStatus` reports one of `not_installed`,
`not_running`, `permission_required`, `ready`,
`disabled_by_owner`, `version_unsupported` or
`root_server_refused`, with server uid/mode/version. Script/rule
holders see the state but not the server identity.

Root-mode Shizuku (server uid 0) is refused unless the owner
explicitly opts in on the phone; shell mode (uid 2000) is the
expected identity. The user service binds on demand, is not a
daemon, and is killed when the gate is disabled or state resets.

Operations are dimensionally enrolled: package × operation class
(`read`, `appState`, `permission`, `appops`, `role`) × sub-target
(permission name, op, or role where applicable). Enrolment is
phone-only. Frecency's own packages are never enrolable or
targetable; critical system packages (SystemUI, Settings,
telephony, package installer, permission controller, Shizuku
itself, shell, Bluetooth, NFC, `android`) are refused for
destructive classes. Commands:

- `privilegedState` (`kind=package|permission|appops|role|setting`)
  — enrolled reads; setting reads need no enrolment.
- `privilegedAppState` (`action=disable|enable|forceStop|clearData`)
- `privilegedPermission` (`action=grant|revoke`) — the permission
  must be declared by the target and runtime/dangerous.
- `privilegedAppops` (`op=runInBackground|runAnyInBackground|
  wakeLock|postNotification|pictureInPicture|startForeground`,
  `mode=allow|ignore|deny|default`)
- `privilegedRole` (`role=home|sms|browser|dialer|assistant`) —
  assign an enrolled package as role holder.
- `privilegedSetting` (`settingId` enum, typed `value`) — only
  `headsUpNotificationsEnabled`, the three animation scales
  (discrete steps 0–5), `stayOnWhilePluggedIn` (bitmask 0–7),
  `wifiScanAlwaysEnabled` and `immersiveModeConfirmations`.
  Enabled-accessibility-services, enabled-notification-listeners,
  package-verifier, location-mode and brightness are permanently
  excluded: Shizuku is not a path to enabling Frecency's own
  accessibility/listener or weakening install verification.

The facade is re-validated server-side inside the Shizuku user
service against the same allowlists; the service refuses any
caller whose uid is not Frecency's, and any process identity
other than shell/root. There is no shell form anywhere in the
AIDL: `version`, `appState`, `permission`, `appops`, `role`,
`setting`, `readState`, `destroy` are the whole interface.

Caps (phone-editable within hard maxima): clearData 5/day
(hard 20), disable 20/day (100), permission grants 20/day
(100), privileged writes 60/hour (600). A write spends its slot
before the binder call, so failed calls still spend and retries
cannot multiply past the cap.

Per-call phone confirmation is required for `clearData`,
disabling the current launcher/IME/telephony/default dialer/SMS
package, permission grants, and home-role assignment. The first
call fails with `privileged_confirmation_required` naming a
confirmation id; the owner approves in the phone dialog; the
identical retry within 10 minutes claims the approval exactly
once. Approvals are bound to the operation digest and requesting
actor and never transfer.

Writes return before/after state. Reversible writes (disable/
enable, permission, appops, role with a single enrolled previous
holder, setting) journal a privileged undo entry, applied
through the ordinary undo commands with a live-state
compare-and-swap: if current state diverged from the recorded
after-state, apply fails with `undo_conflict` and changes
nothing. The read-compare-write is not atomic against a third
party changing state mid-apply; the post-write re-read reports
divergence but a transient overwrite cannot be prevented.
`forceStop` and `clearData` are explicitly non-undoable. Undo is
not a bypass around the forward checks (0.47.1): the restore is
synthesized as the forward request that would produce the
recorded before-state and must pass enrolment and
critical/own-package floors for the restore target, the selector
grant and policy rules for that forward operation, per-call
phone confirmation where the forward call would require it, and
the matching cap class (a restore that disables spends the daily
disable cap; a restore that grants spends the permission-grant
cap). A revoke-only holder therefore cannot undo a revoke back
into a grant. Tampered or non-allowlisted retained entries fail
closed, and privileged undo is refused in safe mode.

Grants (G1): one new read bundle, `privileged.read`
(`dikciz_shizuku_status`, `dikciz_privileged_state`). Writes are
explicit selector grants only (for example
`command.privilegedAppState.action.clearData`); there is no
privileged write bundle. Scripts need the dedicated
`commandPrivileged` bucket; `commandPrivilegedAdmin` is inert.
Widgets and custom apps are denied every privileged cell.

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

## Notification listener and triage

The notification listener service is declared again; Android
leaves it without access until the owner grants listener access
in Android settings, and remote/script actors additionally need
the phone-only second gate (with dormant suspension on enable).

Notification policy is per-app: `metadata` (default for every
app), `full` (title/text visible), or `hidden` (invisible to
remote actors). The default mode cannot be changed away from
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
  owner enrolled in the phone dialog; the bundled
  `notifications-important` widget template uses it. Custom
  apps are denied.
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
`privileged_not_enrolled`, `privileged_grant_suspended`,
`privileged_revision_conflict`, `privileged_state_corrupt`,
`privileged_confirmation_required`, `privileged_cap_exceeded`,
`privileged_critical_package`, `privileged_self_package`.

## Downgrade

Older builds do not declare the accessibility/listener
components or the Shizuku provider and ignore the private
privileged state; gates, enrolments and policy simply do not
exist there. Re-upgrading finds the private state intact, epochs
included, so dormant suspension still applies. Rules using
notification events/commands are rejected by older builds.
