---
title: "Shell sessions for every binding"
description: "Start retained shell sessions, read incremental output, send input, reconnect and stop processes through every supported binding."
permalink: /shell-sessions/
nav_order: 11
parent: "Remote control"
---

# Shell sessions for every binding

Shell sessions expose incremental output through ordinary HTTP, WebSocket, MCP and HTML commands. They reuse the same process-group runner as shellStream. They continue across client disconnects and launcher recreation within the same process. App process death ends the session and its retained history.

## Start

```json
{"type":"shellSessionStart","command":"printf first; sleep 1; printf second","root":false}
```

Omitting `root` selects the app sandbox (`root:false`). Pass `root:true` for root; root commands require the owner's phone-only Root gate (`filesDir/control/root-gate.json`) to be On and obey the same destructive-command refusal list (`root_command_refused`) and 120 s / 256 KiB caps as Shizuku. While Root is On, scoped tokens also need root authority (and must not be dormant-suspended) to start an App-route session; while Root is Off, not checked or Damaged, scoped App-route sessions are refused (`root_gate_shell_refused` / `root_gate_corrupt`). Android privileges and owner approval still apply. Start returns a streamId and current metadata; acceptance is not successful command execution. Read the terminal event for the actual outcome.

| Option | Default | Range |
| --- | --- | --- |
| timeoutMilliseconds | 30000 | 0 through 2147483647; zero explicitly runs until stopped or process exit. |
| chunkBytes | 4096 | 1 through 65536. |
| bufferBytes | 1048576 | 65536 through 8388608; must fit twice chunkBytes plus 1024 metadata bytes. |
| maximumEvents | 1024 | 1 through 4096 retained events. |
| retentionMinutes | 60 | 1 through 1440 after completion. |

At most four sessions run concurrently. At most sixteen active/terminal records remain in the process, with a total reserved buffer budget of 32 MiB. Forget terminal records or wait for retention expiry to free capacity. Expired records are pruned when another session command runs.

## Read and reconnect

shellSessionRead requires streamId. Start cursor at zero. Optional limit is 1 through 200, default 50. Optional waitMilliseconds is 0 through 30000, default zero; it waits for another event or completion when caught up. Follow nextCursor until active is false and hasMore is false. Pages also respect the shared response-byte budget, so fewer than limit events can be returned.

Events preserve sequence, event kind and binary outputBase64. Decode each output event and concatenate its bytes in order. Do not concatenate independently decoded UTF-8 strings when a character can span chunks. Started, heartbeat and complete events are not output bytes.

Completed metadata and the complete event report state, exitCode and total outputBytes. A nonzero command exit remains a normal exited session with that exit code. Failed startup can include a specific code such as root unavailability. Inspect it rather than treating a successful read as successful execution.

The ring retains the newest bounded history. historyGap and lostEvents explicitly report a cursor older than retained data; firstSequence identifies the earliest available event. Never claim complete output after a gap. Increase start-time buffer/event limits or consume sooner. A cursor ahead of produced events is invalid. Retained reads are repeatable and do not consume history.

## Ownership, turn-off cleanup and output dropping

Each session records its starter, whether the starter was scoped, its route (`app` or `root`), and the Root gate phase at start:

- **App route started while Root is *Never on***: any caller with the read cell may read, list, stop or forget it across connections, as before.
- **App route started in any other Root phase**: only the starter and the owner may access it; a scoped starter must still pass the App-shell check.
- **Root route**: only the starter and the owner may access it, and only while the Root gate allows that caller (`requireRoot`).

Callers without access do not see a session in `shellSessionsList` (not even in `total`) and receive `shell_session_not_found` for `shellSessionRead`, `shellSessionStop` and `shellSessionForget`.

When the owner turns Root off (or resets the gate), Frecency stops every Root-route stream and session and every App-route one started by a scoped caller, drops their retained output (`outputDropped: true`, `outputDroppedReason: "root_gate_disabled"`), and scrubs stored result text and `stdoutTail` from finished Root command jobs. The owner's own App-route sessions stay running. Turning Root on stops running scoped App streams that no longer pass the App-shell check via the stream watchdog.

## Stop, inspect and release

shellSessionStop requests cancellation by streamId. Keep reading until active is false. Cancellation kills the owned process group using the existing runner and does not undo prior effects.

shellSessionsList pages metadata newest first with offset/limit, total and hasMore. It exposes no output contents. This can recover IDs after a transport reconnect.

shellSessionForget removes a terminal session and its retained output. It refuses an active session; stop and observe completion first. Unknown, expired or forgotten IDs return shell_session_not_found. IDs and data do not survive process death.