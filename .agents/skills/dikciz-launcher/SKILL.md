---
name: "dikciz-launcher"
description: "Install and operate Dikciz Launcher on an owner-selected Android device. Use when controlling its home, HTML widgets, files, shell sessions or command jobs through MCP, HTTP or WebSocket. Source builds use the Android Lab skill."
homepage: "https://github.com/psyb0t/dikciz-launcher"
user-invocable: true
metadata:
  openclaw:
    requires:
      bins: [python3]
permissions:
  network: "Connect only to the owner-selected Dikciz phone endpoint."
  shell: "Run the documented controller or explicitly requested ADB installation. Device shell commands require explicit task scope and remain subject to Android access."
  filesystem: "Read supplied APKs and task inputs; save requested screenshots, transfers and results in the task workspace. Keep bearer credentials in the secret environment."
---

# Dikciz launcher

Use this skill to install and operate Dikciz, not to develop its Android source or manage Android Lab.

## Security & safety

Operate only the selected owner-controlled device and requested resources. Reset, uninstall, SMS, file changes, privileged commands and permission changes require the owner's requested scope. A connection request alone does not authorize them. Use the configured secret environment for bearer credentials; never include them in prompts, command arguments or tracked files. Native commands use Android permissions. Shell runs in the app sandbox by default; root needs `root: true` or `backend: "root"` and the owner's phone-only Root access gate.

## When to use

Install an existing APK or operate the launcher, files and apps through its discovered APIs. Use direct native commands before UI tapping when they cover the task. The phone runs the MCP server; the client supplies its reachable `/mcp` URL and optional bearer credential.

## When NOT to use

Source edits and builds use the separate Dikciz Android Lab skill. This skill does not grant Android permissions, bypass the lock screen, make private endpoints public or imply unrestricted system access.

## Install or connect

Read [references/setup.md](references/setup.md) for APK installation, Android access, port forwarding, and connection checks. Take the APK and target device from the user. If either is missing or ambiguous, ask. Do not build an APK or start an emulator just to install one.

For a scoped connection, read `remoteAccessInfo` or `dikciz_remote_access_info` first. Use the owner's selected token grants; do not escalate a `remote_permission_denied` response through shell, UI, SDK calls or another binding. Tool discovery/search is permission-filtered, including provider/action enums. [Token management](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/remote-access-tokens.md) requires owner authority or explicit credential-administration grants, which can delegate owner-equivalent access. Read the [complete grant definitions](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/token-permissions.md) and [developer manual](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/developer-manual.md) for exact JavaScript bindings.

For an already connected launcher, discover its live contract before sending commands:

```bash
python3 scripts/dikciz-control.py websocket controlStatus --port 19101 --pretty
python3 scripts/dikciz-control.py websocket automationStatus --port 19101 --pretty
python3 scripts/dikciz-control.py mcp-tools --port 19102 --pretty
```

These examples use the repository's client and the forwarding ports in the setup reference. Use the actual client path, host and forwarded ports for the user's installation. A configured MCP client can connect directly to the forwarded `/mcp` endpoint instead.

## Use the launcher

Read [references/capabilities.md](references/capabilities.md) to choose among the supported features. It catalogs the launcher, configuration, event sources, actions, HTML bridge and remote controls, with links to their exact schemas.

- For Home selection, pages, app shortcuts, provider widgets, themes, and the native settings UI, read the [user guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/user-guide.md).
- For saved configuration, pages and widget files beneath `/sdcard/Dikciz/`, read the [configuration guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/dikciz-configuration.md) before editing them.
- For HTML bridge calls and events, read the [scripting tutorial](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/scripting-tutorial.md).
- For WebSocket envelopes, MCP tools, semantic UI actions, screenshots, and device commands, read the [automation-control guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/automation-control.md). Discover the running build's names, fields and limits through `controlStatus` and `tools/list` rather than inventing them.

For arbitrary file browsing, binary upload/download and shell output, read the [files and shell guide](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/files-and-apks.md). HTTP JSON commands share the MCP listener at `/v1/automation`; they require no MCP session. File APIs use Android permissions granted to Dikciz.

Start with `snapshot`, `homeGet`, `configGet`, or the matching discovered MCP read tool. Use returned semantic IDs and page/widget addresses for actions. Read a fresh snapshot after an action to verify the change. Android accessibility actions require the phone owner to enable Dikciz's Accessibility service; ordinary launcher controls do not require it.

The bundled home has four pages: Home combines time/weather, app icons ranked by optional Usage access, and native Phone/Camera/Settings/store shortcuts; Tools has agenda and voice notes; Device has live battery and resource gauges, process CPU history and per-core data where Android exposes it. Home torch and speech demonstrations start only on a tap. Native app and group dragging starts after Android's touch and hold delay. The tile highlights on contact and lifts when ready. Release after the hold opens edit actions. Updated Most used documents subscribe to packageChanged for immediate removal. widgetGet exposes HTML eventSubscriptions, and JSON patchWidget replaces that array through the saved-configuration validator. appCatalogue reports nullable foregroundMilliseconds and usage availability; deviceState reports bounded per-core fields and an explicit non-requestable system CPU restriction. Native torch `durationMilliseconds` from 1 to 5000 bounds an on request independently of JS timers. Customized homes are preserved; untouched starters may refresh on update. Recording starts only on a tap and saves under its widget directory; deleting that widget removes its saved audio. Long press HTML content or its top handle for whole-document controls. Edit exposes HTML, CSS, JavaScript and state. Complete WebView templates are available in the HTML widget library, including system metrics and BTC/USD with economic news. Goblin adds manual speech, finite local alien audio, timed torch pulses and visible-page weather checks. The native picker can add third-party provider widgets. There is no background script runtime (removed in 0.97.0). Android permissions, special access and root remain device-controlled.

## Diagnostics

Diagnostics live under Settings > Diagnostics: Overview (tsnet/MCP status, logs, bundle), Automation debugger, Command activity, Resources and logging. For event-to-command history, fetch dikciz://docs/guides/automation-debugger.

## Offline documentation and reusable search

Use `dikciz_search_query` for an unfamiliar procedure before enumerating resources. Search a short task in collection `docs`, then read only an exact returned URI with `resources/read` or use `dikciz_search_read` with collection and ID. Collection `tools` returns ranked installed schemas that can be called directly. Search runs locally without a model or network. Reuse current contracts until the installed build or access context changes. See [offline search](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/search.md) for aliases, spelling correction and bounded pagination.

Owner collections require explicit requested indexing through `dikciz_search_index`. Do not crawl private files or messages merely to populate search. Built-in collections are protected. Read-only turns hide writable tool contracts and reject index mutations through the trusted executor.

## No background scripts

The Lua/JavaScript background script runtime was removed in 0.97.0. HTML widgets receive subscribed events only while rendered; background automation belongs in an external app or a remote client reading the event journal. Legacy `scripts/` and `automation/` directories on disk are left untouched and ignored.

## Complete capability reference

Read [operations](references/operations.md) for files, notification management and durable jobs, [capabilities](references/capabilities.md) for the inventory, [hardware and speech](references/hardware-and-speech.md) for native operation choices, and [setup](references/setup.md) for connection and package identity. The public [documentation index](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/index.md), [command reference](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/command-reference.md) and [coverage table](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/capability-coverage.md) cover accepted fields and implemented/remaining features. The installed server can serve short resources one section at a time. Read the [typed actions](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/typed-actions.md) for action fields, and [Android access](https://github.com/psyb0t/dikciz-launcher/blob/main/docs/android-access.md) for feature grants and foreground restrictions. New commands require a build that advertises them; do not infer availability from the latest documentation alone.

## Boundaries and completion

An installation or connection request does not authorize resetting the home, uninstalling apps, replacing all configuration, enabling device administration, or running privileged shell commands. Explain the effect and obtain explicit approval for those operations. `shell` runs in the app sandbox by default (`root: false`); request root only with approval, using `root: true` or `backend: "root"` (requires the phone-only Root access gate in Frecency Settings, Root access). Do not fall back to root after a denied action.

Preserve `/sdcard/Dikciz/` and the user's existing home. Keep bearer passwords in the user's secret environment, never in command arguments or public files. Forward only the selected device's ports to host loopback.

Finish after the requested installation or action is verified on that device. A queued automation event is not proof its actions succeeded; check command status and logs. Report access denials and connection failures instead of claiming completion.

For command history, measured resource use and visual rules, fetch dikciz://docs/guides/operations. For encrypted home archives, fetch dikciz://docs/guides/backups and preview before any confirmed restore.
