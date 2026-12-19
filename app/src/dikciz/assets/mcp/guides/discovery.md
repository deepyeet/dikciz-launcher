# Discover the running build

Call `frecency_device_info` first. Its `application` reports the serving package, version, process and `instanceId`. Release is `eu.psyb0t.dikciz.launcher`; debug adds `.debug`. Updating one does not update the other. Both can read the same public configuration and compete for listener ports.

Use `frecency_search_query` with collection `docs` to find a procedure, or collection `tools` for ranked installed contracts. Read exact result URIs without enumerating resource pages. Call `tools/list` when a complete schema catalog is needed. Call `frecency_control_status` for live command contracts, ports, events and limits. Call `frecency_automation_status` for widget subscription and Android access state. Do not infer tool names by converting camel case; use discovery.

MCP `tools/call` wraps a command result in `structuredContent` and text blocks. Inspect `isError`, the command envelope, each action outcome and any `permissionRequest`. An HTTP success status only means the protocol request reached the server. A batch may contain both completed and refused actions.

WebSocket and plain HTTP use `{ "requestId": "<UUID>", "type": "<command>", ...fields }`. They return a correlated `result` or `error` envelope. MCP, HTTP, WebSocket and HTML bridge owner requests share the command target's procedures and access checks. Transport envelopes and streaming delivery differ.

Use fresh `snapshot` results after UI changes. Semantic IDs and Accessibility snapshots describe a particular screen. Verify a resulting state before continuing a dependent operation. For delayed operations such as APK installation and restart, poll the documented completion signal.

[UI guide](frecency://docs/guides/ui). [Permissions](frecency://docs/guides/permissions).

With an explicit `command.capabilities` grant, `frecency_capabilities` reports the caller's own grants, callable feature registry and tools from a per-actor allowlist; it is not a baseline tool. `frecency_state_snapshot`/`frecency_state_diff` capture grant-filtered, actor-bound state sections for change detection. Configuration carries structural/full canonical revisions; `frecency_config_diff` previews document changes by stable ID, and `frecency_undo_list`/`frecency_undo_preview`/`frecency_undo_apply` expose the journaled pre-images (apply needs confirm plus mandatory expectedCurrentRevision CAS).
