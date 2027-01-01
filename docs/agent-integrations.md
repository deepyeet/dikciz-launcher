---
title: "Agent integrations"
description: "Connect Claude Code, Codex and other MCP clients to the phone, configure bearer authentication and install the packaged agent instructions."
permalink: /agent-integrations/
nav_order: 6
parent: "Remote control"
---

# Agent integrations

The Android APK is the MCP server. Each owner supplies a reachable phone endpoint such as `http://phone.example:19002/mcp` and, when enabled, an owner credential or scoped bearer token. There is no shared hosted phone service. The plugin supplies operating instructions; the MCP connection points directly to the installed launcher. Use [private-network setup](automation-control.md#connect-without-usb) first.

## Assistant

The launcher's assistant button opens the Muse app (`com.facebook.aura`) when installed, and falls back to the app drawer otherwise. There is no built-in chat or provider configuration in the launcher.

Where shared text and links are sent can be changed on the phone: **Settings**, **Power and automation**, **Bridges**, **Choose assistant app** lists every app that accepts shared text. The choice is stored as `launcher.assistant` (`{"version": 1, "component": "package/class"}`) in the configuration document. With no choice, text and links go to Muse when it is installed and otherwise Android shows a chooser. Only text and link sends follow the choice: launching, dictation and the Ask notification stay with Muse, and archive protection and pending-notification counts stay tied to the Muse package, so a chosen app inherits neither. Command names (`museOpen`, `museStatus`) do not change; `museStatus` reports `assistantComponent` and `assistantMode`.


## Find procedures and tool contracts

Use `frecency_search_query` with collection `docs` for relevant operating guides and recipes, then read the exact returned documentation URI. Collection `tools` returns ranked installed schemas directly. Reuse current contracts while the build and access context remain unchanged. The embedded assistant exposes `phone_search` and uses the same engine for `phone_tools`. Search is local and requires no embedding model. See [offline search](search.md) for separate owner collections, aliases, spelling correction and access rules.

## Codex

The repository skill is available from [`.agents/skills/dikciz-launcher/`](https://github.com/psyb0t/dikciz-launcher/tree/main/.agents/skills/dikciz-launcher/). The Codex plugin manifest packages those instructions. Add the phone as a separate Streamable HTTP server using the real endpoint:

```bash
codex mcp add dikciz --url http://phone.example:19002/mcp --bearer-token-env-var FRECENCY_REMOTE_BEARER_TOKEN
```

Load the token into that environment variable from your secret store before starting Codex. Omit the bearer option only when phone authentication is disabled. This command configures the client, not the phone listener. It does not install the APK or grant Android access. (`DIKCIZ_REMOTE_BEARER_TOKEN` remains accepted as a legacy alias by the supplied client; new setups use `FRECENCY_REMOTE_BEARER_TOKEN`.)

## Claude Code

The Claude plugin declares `mcp_url` and sensitive `bearer_token` user configuration. Set the URL to your phone's complete `/mcp` endpoint and the token to the selected bearer credential. Its MCP mapping uses those values, not a maintainer endpoint. Without the plugin, configure a remote HTTP MCP entry with the same URL and `Authorization` header in your private client configuration. Do not place actual credentials in repository settings.

From a repository checkout, load the local plugin with:

```bash
claude --plugin-dir .agents
```

The manifests are packaged under [`.agents/`](https://github.com/psyb0t/dikciz-launcher/tree/main/.agents/). Marketplace publication requires the corresponding central catalog entries to be released. Do not treat an unlisted plugin as already installable by marketplace name.

## Other MCP clients

Use Streamable HTTP at `/mcp`. Modern clients use stateless discovery; legacy clients initialize and use their negotiated session. List tools and fetch `frecency://docs/index` through resources. Follow resource pagination. Prefer focused guides and recipes over reading every section. Authentication is a static bearer credential, not OAuth. Endpoints have no built-in TLS; use an encrypted private network or a correctly configured HTTPS gateway.

## Operating contract

1. Read `deviceInfo` and `controlStatus` to identify package, version, supported commands and listeners.
2. Inspect `automationStatus` for Android access. Set `autoRequestPermissions` only when owner review is intended, then explicitly retry after access changes.
3. Read fresh snapshots and use returned identities. Prefer direct data and hardware commands to UI tapping when implemented.
4. Treat acceptance, submission, completion and actual observed effects separately. Poll SMS and APK status. Reconnect and compare launcher instance IDs after restart.
5. Read the requested outcome back. Respect unavailable hardware, secure windows, app sandboxing and Android privilege boundaries.

No plugin lifecycle hook runs a local shell or installs an Android package. Explicit MCP tool calls can act with the phone's granted permissions. File writes, shell, SMS, app installation and configuration reset require the owner's requested scope. Sensitive phone data stays between the phone and the configured client except when a requested operation sends it elsewhere, such as SMS or the selected system speech provider.

## Directory metadata

No MCP registry or directory identity is claimed for this fork: there is no `server.json` registry descriptor and no `glama.json` maintainer file, and no catalog listing should be assumed submitted, reviewed or approved. A private phone address is not a public hosted MCP endpoint. Any future public catalog submission must describe installation of the APK and user-supplied connection settings accurately, advertise no shared remote URL and no invented npm or Docker package, and establish its own registry identity first.

Use a separate [named token](remote-access-tokens.md) for each external agent. Read `frecency_remote_access_info` and discover its filtered catalog before invoking tools. A denied call cannot gain additional access through a different transport. Local owner bindings (HTML/JavaScript) retain their direct owner access.
