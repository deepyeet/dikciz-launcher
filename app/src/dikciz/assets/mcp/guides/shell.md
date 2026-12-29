# Shell and streaming

`shell` runs `/system/bin/sh`. `backend` selects the identity: `app` (launcher user, default), `root` (owner-approved `su`, behind the phone-only Root gate in Frecency Settings, Root access), or `shizuku` (ADB shell uid 2000 through the owner-gated Shizuku bridge). Without `backend`, the legacy `root` boolean applies (`true` = su, absent/false = app user); a `root` value contradicting `backend` is rejected. Denial never silently switches execution scope.

The Shizuku route needs the phone-only bridge gate on (dock Shizuku tile or Accessibility, notifications and Shizuku), Shizuku running, and the owner grant in the Shizuku prompt; a root-mode Shizuku server is refused. `privilegedGet` reports the live bridge state (`not_installed`, `not_running`, `permission_required`, `ready`, `disabled_by_owner`, `root_server_refused`). Shizuku runs are capped at 120 s and 256 KiB output, and plainly destructive package/device commands (pm uninstall/clear, reboot, factory reset, rm -rf /, mkfs, raw block writes) are refused. An ADB-started Shizuku dies on reboot and cannot self-start.

Ordinary commands default to `timeoutMilliseconds: 30000` and `maxOutputBytes: 65536`. Requests can choose a timeout from 1 through 2147483647 milliseconds and output from 1 through 1048576 bytes. Allow transport time beyond the process deadline. Read `executionScope`, `exitCode`, `output` and `outputTruncated`. Nonzero exit is a completed process result. A timeout is an error. Truncation means output exceeded the requested byte budget.

Use `shellStream` for continuous output. Its default timeout is zero, meaning run until stopped or disconnected. `chunkBytes` defaults to 4096, maximum 65536. There is no cumulative output ceiling; slow consumers are disconnected. Output is base64 to preserve binary bytes and split UTF-8. Four streams are permitted per listener.

WebSocket delivers stream events on the command connection. HTTP uses SSE. MCP uses SSE `notifications/message` followed by a final tool result. MCP requests must opt in to `info` or `debug` logging in per-request metadata; the supplied client does this.

Keep the originating connection/session and `streamId`. Use `shellStreamStop` from its owner or close the response to stop the process group. Reconnection starts a new process and does not replay output.

An app shell differs from ADB shell. Other apps' private data and full logcat generally require separate privileges; force-stop prefers the Shizuku bridge when ready. Never claim a shell command succeeded without checking its exit status and intended effect.

[Stream logcat](frecency://docs/recipes/stream-logs).
