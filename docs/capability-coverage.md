---
title: "Capability coverage"
description: "Check which Android and Frecency capabilities are implemented, partial or platform restricted, with the corresponding guides and boundaries."
permalink: /capability-coverage/
nav_order: 9
parent: "Developer manual"
---

# Capability coverage

This table describes dedicated Frecency operations. Generic intents, shell and Accessibility can cover additional tasks, but do not turn them into a typed API. The installed build's discovery is authoritative: 196 `frecency_*` tools at 0.114.0 (195 captured; find-act capture owed). New commands in this working version are not present in older APKs.

| Area | Implemented | Remaining |
| --- | --- | --- |
| Launcher | Pages, grid, widgets, shortcuts/groups, themes, layout profiles, editing and full configuration as plain files under `/sdcard/Frecency/` | Continued platform compatibility and focused UI improvements. |
| HTML widgets | Placed HTML/CSS/JavaScript widgets with a consented data surface: agenda, contacts, notifications, device status, clock, weather, Muse status and frecency projections render only after the owner consents each widget's exact address and source hash. 12 bundled packages | Widgets receive events only while rendered; there is no background script runtime (removed in 0.97.0). |
| Search | Frecency-ranked app search with one keyboard-aware fuzzy scorer (adjacent-key typos, transpositions, segment initialisms) shared by drawer, categories, search providers, the MCP app catalogue and the Frequent apps widget; search providers, categories and a frequent-apps dock; offline search collections over launcher-owned content | Semantic embeddings and automatic private-data crawling are not implemented. |
| Automation and events | Typed actions, widget event subscriptions (battery, charging, screen, connectivity, calendar, contacts, notifications, packages, alarms, custom events), durable event journal with named consumers, policy, confirmation, rate limits and audit. See the [automation service audit](automation-service-audit.md) | Background automation belongs in an external app or a remote client reading the journal; Frecency does not run background scripts. |
| Accessibility and notifications | Semantic UI snapshots, tap/swipe/text and global actions, screenshots, notification listing and control, Do Not Disturb, each behind owner-enabled gates with demand-tiered idle | Accessibility and notification access are owner-enabled Android services; without them those operations report unavailable. |
| Bridges | Termux and Tasker bridges, share targets and inbox, Android roles, app shortcuts | Bridges delegate to the external app; Frecency does not sandbox what it runs. |
| Agent cards | Structured home cards an authorized agent can post, bounded by owner quiet-hours, priority, expiry and anti-spam policy | Cards are display and action prompts, not a chat surface; there is no built-in model or provider configuration. |
| Remote control and token grants | Streamable HTTP MCP plus HTTP/WebSocket command planes on loopback, optionally on a private network or the embedded tsnet node; scoped bearer tokens with explicit per-command grants, finite selector combinations, token lifecycle and caller-scoped jobs | Operation grants are device-wide unless an API explicitly binds a resource to a caller. Shell, arbitrary intents, bridges and credential administration can delegate broad authority. |
| Files and shell | Bounded file list/read/write/manage commands with whole-file SHA-256 on request, a metadata-only file index over bounded roots, owner shell sessions and streams, durable command jobs with idempotency and cancellation | Document-provider workflows and recursive copy are not implemented. |
| Data surface | Off-by-default, owner-enrolled read projections and allowlisted content-provider queries; calendar/contacts observers need both the Android permission and enrolment | Projections are deliberately narrow (contacts never expose numbers or emails); there is no general private-data API. |
| Packages and apps | App catalogue, icons, shortcuts and actions, package inspection, archive, launcher handoff | APK installation was removed in 0.53.0 and is not coming back without a new decision. |
| Display | Launcher and actual-display screenshots, semantic snapshot and UI dump | Screen recording and OCR/barcode tools were removed in 0.53.0. |
| Backup and recovery | Encrypted local backup with preview and coordinated rollback recovery, configuration undo, crash and launcher logs, diagnostics bundles | Config sync, NAS backup and update-check were removed in 0.53.0; sync the plain files yourself. |

## Removed, not planned

Removed in 0.53.0 by owner decision and not to be re-added without a new decision: the phone companion (Safety/Places/Trips/Devices/Scan/Health/Wi-Fi, SOS, journeys/geofences), custom-app runtime, playbooks and state machines, context modes (layout profiles remain), sensors/presence/wake, config sync/NAS backup/update-check/packages-watch, the device/telephony/SMS/call/health/speech/camera/microphone/Bluetooth/NFC/USB/Wi-Fi-control tool pile, the Android SDK reflection bridge, APK installation, clipboard tools, visual automation rules, and the ML Kit and Health Connect dependencies. The built-in Lua/JavaScript script runtime was removed in 0.97.0. Old backups and configuration still load: removed sections are ignored, unknown grants are inert, and subscriptions for removed events are dropped with a warning.

## Platform-restricted work

Silent permission grants, arbitrary private app data and protected system settings are not ordinary app capabilities. Owner-enabled Accessibility, special access, a device-owner deployment or root can change specific capabilities, but none grants every Android API automatically. Fastboot/bootloader control is outside a running Android app.

Screenshots and Accessibility have foreground and privacy restrictions. A missing permission or disabled service is an explicit result, not a reason to report simulated success.

## Documentation contract

Every added command must update discovery, the appropriate guide, agent references and a focused MCP resource. Tests must exercise the shared command target and actual Android effects or a clearly identified external provider boundary. Do not label a remaining item implemented just because permission was declared.
