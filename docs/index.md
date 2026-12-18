---
title: "Documentation"
description: "Build an editable Android home, write JavaScript and Lua apps, connect an AI, and control phone data through the Frecency guides and API manuals."
nav_order: 1
permalink: /
seo:
  type: WebSite
---

# Frecency Launcher documentation


Teach the assistant your own tricks with [skills, named agents and rules](assistant-library.md). [Encrypted backups](backups.md) keep those files along with your apps and their state.

When a script does something weird, open the [automation debugger](automation-debugger.md) to see which event fired and what the handler did.

<div class="docs-routes">
<div><h2>Use your phone</h2><p>Install the APK, choose your home and grant Android access.</p><p><a href="tutorial.md">Follow the illustrated tutorial</a></p></div>
<div><h2>Build something</h2><p>Write widgets and background scripts with their own saved state.</p><p><a href="scripting-tutorial.md">Build a scripted widget</a></p></div>
<div><h2>Connect an agent</h2><p>Reach your phone over a private network and give each client the access it needs.</p><p><a href="automation-control.md">Connect HTTP, WebSocket or MCP</a></p></div>
</div>

<div class="docs-gallery">
<a href="user-guide.md"><img src="images/user-guide/01-first-launch.png" alt="Frecency starter home with weather, app icons and native dock" loading="lazy" width="190"></a>
<a href="custom-apps.md"><img src="images/custom-apps/todo-watching.png" alt="Travel todo custom app with a GPS arrival task" loading="lazy" width="190"></a>
</div>

## Find a guide

Use the [tutorial](tutorial.md) for installation and first steps, or choose a task below. Download the signed APK from [GitHub Releases](https://github.com/psyb0t/dikciz-launcher/releases/latest). The command reference records accepted inputs; the guides explain Android access, effects and recovery. Discover the installed build before using commands added after its release.

| Task | Guide |
| --- | --- |
| Follow short procedures using exact shared commands | [Recipes](recipes.md) |
| Build apps, scripts and controllers from documented APIs | [Developer manual](developer-manual.md), [JavaScript](javascript-api.md), [Lua](lua-api.md) |
| Look up every token grant and exact operation/action/resource scope | [Token permission reference](token-permissions.md) |
| Follow the illustrated setup, scripting and Android-control walkthrough | [Frecency tutorial](tutorial.md) |
| Find a screen, dialog, menu or recovery step | [Screens and guided workflows](screens.md) |
| Install, choose Home, navigate, edit pages/widgets, manage apps and scripts | [Illustrated user guide](user-guide.md) |
| Browse every bundled page, HTML template and Lua example | [Starter home](starter-home.md) |
| Edit files, themes, grid, widget state, libraries, policies, logging and listeners | [Configuration](configuration.md) |
| Look up every typed action, its fields and Lua policy name | [Typed actions](typed-actions.md) |
| Check Android grants, foreground requirements and privilege boundaries | [Android access](android-access.md) |
| Write Lua and HTML, publish events, use policies and the native bridge | [Scripting tutorial](scripting-tutorial.md) |
| Give clients named credentials with separate grants | [Remote access tokens](remote-access-tokens.md) |
| Connect HTTP/WebSocket/MCP, authenticate, discover and request permissions | [Automation control](automation-control.md) |
| Resume custom and native automation events | [Event replay](event-replay.md) |
| Use modern or legacy MCP clients | [MCP protocol](mcp-protocol.md) |
| Read incremental shell output from any binding and reconnect | [Shell sessions](shell-sessions.md) |
| Restart, hand off release/debug control, inspect packages and capture screens | [Remote device control](remote-device-control.md) |
| Connect Claude Code, Codex and other agents | [Agent integrations](agent-integrations.md) |
| Run Termux/Tasker bridges, open Muse, manage roles/shortcuts and share routing | [Bridges](bridges.md) |
| Accessibility second gate, notification triage | [Privileged bridges](accessibility-notifications.md) |
| Consented data projections, metadata file index, sensor triggers | [Data surface](data-surface.md) |
| Search offline documentation, recipes, tool schemas and owner collections | [Offline search](search.md) |
| Fetch short guides and recipes through MCP | [MCP resources](mcp-resources.md) |
| Inspect activity, pause resources and build visual rules | [Operations](operations.md) |
| Create encrypted portable snapshots | [Backup and restore](backups.md) |
| Submit, poll and cancel durable commands | [Command jobs](command-jobs.md) |
| Dismiss, snooze and reply to notifications | [Notification management](notification-management.md) |
| Look up every discovered MCP input schema | [Command reference](command-reference.md) |
| Check implemented, partial, planned and platform-restricted capabilities | [Coverage](capability-coverage.md) |
| Inspect release changes and migration notes | [Changelog](changelog.md) |
| Build and maintain source or the documentation website | [Source development](source-development.md), [documentation site](documentation-site.md) |
| Build, test and understand product architecture | [Source](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/README.md), [scripts](https://github.com/psyb0t/dikciz-launcher/blob/main/scripts/README.md), [tests](https://github.com/psyb0t/dikciz-launcher/blob/main/tests/README.md), [contributing](https://github.com/psyb0t/dikciz-launcher/blob/main/CONTRIBUTING.md) |

## Outcome rules

A transport reply proves only what its result states. Accepted intents are not verified app launches; submitted SMS is not carrier delivery; an install session is not a completed installation; submitted torch/vibration is not measured physical output. Read the terminal status or observed effect documented for that operation.

Android permissions, special access, roles, hardware, foreground state and system privilege are independent checks. A manifest declaration is not an implementation or grant. Missing capability is explicit. Root shell is optional privileged access, not a portable replacement for ordinary Android APIs.

[Activity, resources and visual rules](operations.md) covers command history, resource measurements, interruption and simulated rule testing.

[Background JavaScript](background-javascript.md) covers the second script backend, headless events, state, limits and archives.
