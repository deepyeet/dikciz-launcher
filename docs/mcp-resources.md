---
title: "MCP documentation resources"
description: "Discover short packaged MCP guides and recipes, search full manual sections and read bounded documentation resources from the installed APK."
permalink: /mcp-resources/
nav_order: 5
parent: "Remote control"
---

# MCP documentation resources

Frecency packages short operating guides and recipes in the APK. MCP clients can discover and read them without downloading the repository or placing its full documentation in a model's context. Search the task with `frecency_search_query` in collection `docs`, then read the relevant returned URI. `frecency://docs/index` remains the browsing entry point. The [offline search guide](search.md) covers ranking, tool contracts and custom collections. The [packaged index](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/assets/mcp/index.md) is the content source.

## Discover and read

Initialization advertises `capabilities.resources: {}` and instructions pointing to the index. `resources/list` returns at most eight descriptors, each with `uri`, `name`, `title`, `description`, `mimeType` and UTF-8 byte `size`. Follow the opaque `nextCursor` until it is absent. Do not synthesize or alter cursors.

Call `resources/read` with one exact URI. It returns one `text/markdown` content record. Every guide in the browsable catalog is at most 4096 UTF-8 bytes. Search also returns manual sections under `frecency://docs/library/`, each bounded to 12000 characters. A read does not bundle linked sections automatically. The browsable resources include connection, permissions, UI, apps, pages, HTML, events, files, shell, logs, security, native Android data and focused recipes. Separate resources cover feature access and typed actions for state/events, device operations and Accessibility. The contact/SMS recipe covers direct lookup, SIM selection, duplicate protection and receipts. The custom-event example splits setup and HTML source into separate resources.

```json
{"method":"resources/read","params":{"uri":"frecency://docs/recipes/event-setup"}}
```

Tool and grant resources (0.104.0) sit alongside the packaged guides,
appended after them in `resources/list`:
`frecency://tools/compact` returns the caller's actor-filtered tool
catalogue in compact form (name, summary, required fields, read-only
flag); the `frecency://tools/{name}` template in
`resources/templates/list` returns one tool's full filtered schema
(`frecency_*`, `dikciz_*`, or bare base name; unknown or unauthorized
names return not-found without leaking existence); and owner-only
`frecency://grants/named` returns the named-grant catalogue. These
derive from the same filtered catalogue as `tools/list`, including
enum narrowing for scoped tokens, and fail closed when remote auth is
enabled and the caller has no access.

This shows the method and parameters only. A real request needs the JSON-RPC envelope and its protocol mode: modern request metadata/routing headers, or a negotiated legacy session. Existing clients handle those details. `resources/templates/list` returns the `frecency://tools/{name}` template. These packaged resources do not advertise subscriptions or list-change notifications.

SIM reads have a dedicated [numbers and permissions guide](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/assets/mcp/guides/sim.md).


## Use the supplied client

Run from a checkout so companion modules are available. Replace `phone.example` and the port with the phone's actual endpoint. The client reads bearer credentials from `FRECENCY_REMOTE_BEARER_TOKEN` (`DIKCIZ_REMOTE_BEARER_TOKEN` is a legacy alias).

```bash
python3 scripts/frecency-control.py mcp-resources --host phone.example --port 19002 --pretty
python3 scripts/frecency-control.py mcp-read frecency://docs/index --host phone.example --port 19002 --pretty
python3 scripts/frecency-control.py mcp-read frecency://docs/recipes/event-setup --host phone.example --port 19002 --pretty
```

Pass the returned `nextCursor` to `mcp-resources --cursor '<returned-cursor>'` for another page. Each CLI operation manages its own connection. The supplied client uses modern stateless requests; legacy clients initialize and close negotiated sessions.

## Version and access

Content describes the serving APK. Use `deviceInfo` to identify that package and version, `tools/list` for executable schemas, and `controlStatus` for live limits. Recipes require verifying persisted or visible effects after a request. The event recipe proves a rendered HTML acknowledgement.

Resource requests use the existing bearer, browser-Origin and protocol-mode checks. Reads accept only exact packaged guide or indexed manual-section `frecency://docs/` URIs. They never read device paths, follow external URLs or expose credentials. Invalid parameters and unknown URIs return JSON-RPC `-32602`; unknown-resource errors include the URI in `error.data.uri`. Packaged-content load failures return `-32603`.

These are MCP resource methods. Search and full-text reads also have shared HTTP, WebSocket and HTML commands described in [offline search](search.md). Other command APIs retain the shared contract described in [automation control](automation-control.md). See [connection setup](automation-control.md#connect-without-usb) and the [source map](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/README.md) for transport and implementation details.

Speech recognition and hardware controls have separate focused guides. Read `frecency://docs/guides/speech` for recognition modes and cancellation, or `frecency://docs/guides/hardware-controls` for torch, vibration, settings and device inventories.

## Operations and recovery guides

Short resources frecency://docs/guides/operations and frecency://docs/guides/backups cover activity and encrypted restore. See [the guide](operations.md).

The [developer manual resource](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/assets/mcp/guides/developer-manual.md), at `frecency://docs/guides/developer-manual`, explains how to retrieve the complete JavaScript, command and token references as bounded searchable sections.
