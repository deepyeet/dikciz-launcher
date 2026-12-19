---
title: "Operations"
description: "Inspect command activity and measured resource use and pause background work with explicit outcomes."
permalink: /operations/
nav_order: 7
has_children: true
---

# Activity and resources

Something's still running and you want to know who started it? Open **Settings > Diagnostics > Command activity** (Resources is the sibling section). The activity view shows caller identity, command, request ID, duration and status. It records metadata without command arguments, SMS bodies, screenshots, shell text, provider responses or credentials.

## Automation debugger

Open **Settings > Diagnostics > Automation debugger** for paged event and command traces and payload inspection. The Diagnostics section selector also reaches the health overview, command activity, resources and logging configuration. Read [the debugger guide](automation-debugger.md) for retention, causal IDs and recorded events.

## Activity history

The [screen walkthrough](screens.md) shows activity filters, resource measurements and pause confirmation. Filters change the displayed history; pausing a resource requires its separate confirmation.

HTTP, WebSocket, MCP and local owner commands share the activity recorder. Local widgets retain their source identity. The activityRead command accepts limit, offset, optional exact actor, optional outcome, command, since/until epoch milliseconds and mutatingOnly. Outcomes are running, completed, rejected, failed and interrupted. The problem filter combines the last three problem states.

Each row is joined with audit fields when available: an HMAC argument digest over an allowlist-inverted projection (free text, passphrases, tokens, bodies and shell text are excluded by construction), the digest epoch, `authorizedBy` naming the deterministic granting rule (explicit grant, bundle, baseline or owner), the parent activity, and the hash-chain position (`seq`, `prevHash`, `rowHash`). Finalised audit rows form an HMAC hash chain in a separate private database; pruning removes only a prefix and leaves a signed checkpoint, and every activityRead response carries the chain head and checkpoint. `verifyChain:true` verifies the returned page plus checkpoint continuity. Authenticated denied attempts coalesce per actor, command, code and minute into chained summaries plus live aggregates flagged `unfinalised`; unauthenticated attempts only increment per-transport counters and never enter the chain. Audit keys are generated on the device and wrapped with an Android Keystore key when available; the key storage mode is reported rather than hidden.

History survives process death. Retention defaults to 10,000 finished records and seven days; the owner can change both (1-90 days, 100-100,000 records) and rotate audit digest keys with `activityConfigure`, which is owner-only even for a holder of its explicit grant. Work still marked running when the process restarts becomes interrupted with outcomeKnown=false. A completed command does not imply an external effect was verified. Inspect the operation's own result, such as activity-launch verification.

## Capabilities, state and undo

`capabilities` (explicit `command.capabilities` grant only; not a baseline tool and in no bundle) reports build, caller, feature registry and callable tools from a per-actor field allowlist. A scoped caller sees only its own grants, expiry and rate, features it can call, and its own keep-awake leases; transports, bridge readiness, audit counters and other actors are owner-only. Bridge readiness (Termux/Tasker/Muse/share) is reported from live gate state; see [Bridges](bridges.md) and [Privileged bridges](accessibility-notifications.md).

`stateSnapshot` captures device, launcher, foreground, notification-count and app sections filtered against the caller's underlying grants, at capture and again at read, so revoking a grant shrinks a stored snapshot. Snapshots are actor-bound (another actor's snapshot ID reads as not found), capped at 64 snapshots, 256 KiB each and 24 hours. `stateDiff` diffs two stored snapshots or two client documents under fixed caps (200 changes, depth 8, 64 KiB encoded) and reports truncation with per-cap counts. Notification sections carry counts only, never titles or text; the foreground package needs usage authority.

Every structural configuration save is journaled before it writes. `undoList` shows metadata only (non-owners see only their own entries), `undoPreview` diffs the current configuration against a pre-image with source redacted to hashes unless the caller holds config authority and asks, and `undoApply` requires `confirm:true` plus a mandatory `expectedCurrentRevision` compare-and-swap. Undo is itself journaled, so it can be redone. Its scope is the configuration document only: runtime state resets, and provider bindings, assets, activations and security policy are reported as not restored rather than silently claimed. Privilege-touching rollbacks (unknown namespaces) need the owner or config authority. Eviction is partitioned per actor, so a flooding token cannot erase the owner's undo history.

Presence, wake and keep-awake commands were removed in 0.53; there is no presence/in-hand gate on input injection.

The activityCancel command takes activityId from a history row. It requests thread interruption for running work. The Android main thread is never interrupted; main-thread work needs its subsystem stop action. Cancellation is best effort, does not roll back effects and does not prove Android stopped an accepted operation. Read history again and use the subsystem's dedicated stop command where available.

History and administration require owner access.

## Resource measurements

The resourceUsage command returns process CPU, memory/storage measurements, UID network counters, command executor CPU grouped by caller, and configured HTML widgets with their event subscriptions. Counters describe their measurement scope:

- Network counters cover the Android UID since boot.
- Command CPU covers the executor thread and excludes main-thread and WebView JavaScript work.
- Android does not expose reliable per-widget battery drain. The batteryAttributionAvailable field is false.
- The resource page samples only while visible. CPU needs two samples before reporting a percentage.

The resourceControl command takes target widget or activation. Widget disables the exact HTML wrapper and also requires pageId; activation pins exact widget units. A legacy `scriptId` field is rejected with an explicit removed-runtime error. Configuration reload stops future deliveries; an action already in flight may finish.

The resource result reads the current saved home and lists its HTML widget subscriptions and retained visual captures. Shared-storage access is required to inspect configured resources. It cannot identify which individual JavaScript timer consumed battery. Use the measured process trend, source identity and explicit pause controls to isolate the cause.

## No visual rules or scripts

Visual automation rules and the Lua/JavaScript script runtime were removed (rules in 0.96.0, scripts in 0.97.0). Background automation belongs in an external app or a remote client reading the event journal.

The activity page defaults to Actions. All activity includes reads; Problems combines rejected, failed and interrupted work. Refresh pauses while reading scrolled history. Both tabs and confirmation dialogs remain available to semantic UI commands.

The resource screen shows HTML widgets, live visual capture and the five largest recorded callers. The API retains the full configured inventory for inspection.

## On the phone

<p><img src="images/operations/activity.png" alt="Persistent command history with an Actions filter, caller identity and outcomes." width="280"></p>
