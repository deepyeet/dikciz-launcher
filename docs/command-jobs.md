---
title: "Durable command jobs"
description: "Submit durable commands, poll results, cancel queued work and apply idempotency, caller ownership and permission checks across restarts."
permalink: /command-jobs/
nav_order: 9
parent: "Remote control"
---

# Durable command jobs

`jobStart`, `jobStatus`, `jobsList` and `jobCancel` share the ordinary command dispatcher across HTTP, WebSocket, MCP and HTML. Use them when a request should continue after its transport disconnects. Shell streaming remains a connection-owned stream and is not a job.

## Remote authorization

An explicit jobStart scope is not permission for its nested command. The host checks nested grants and SMS address rules before queuing, then carries the verified caller identity and read-only restriction into the shared executor. Credential changes/revocation stop subsequent authorization checks. A scoped caller can list, read and cancel only its own jobs; owner bindings can inspect all jobs. Idempotency keys are scoped to caller identity. The outer submission and the nested execution each count as accepted ordinary commands for rate limits. Interrupted work is not replayed.

Older records without a caller tag belong to the local owner. Scoped tokens cannot read them. Named credentials now have separate idempotency namespaces, so inspect older submissions with owner access before retrying them after an upgrade.

## Submit and retrieve

Submit a full ordinary command and a unique `idempotencyKey`:

```json
{"type":"jobStart","idempotencyKey":"example-sample-1","command":{"type":"deviceInfo"}}
```

The response gives `jobId`, `state`, creation/expiry times, cancellation state and `deduplicated`. An identical key and command return the same job. Changed content returns `job_idempotency_conflict`. Retention is part of the original submission; reusing the key does not extend it. Set `retentionHours` from 1 to 720; default 168 hours. There are at most 256 retained jobs and two concurrent workers. Expired terminal records are removed when a job command runs. Full capacity returns `job_capacity`.

Use `jobStatus` with `jobId`. Its `response` preserves the original ordinary command envelope, including result data, errors and permission recovery. `jobsList` accepts `limit` 1 through 200, default 50, and nonnegative `offset` up to 1000000. It returns metadata, `total` and `hasMore`, newest first. Results are omitted from the list. Follow the returned count and fetch each needed result separately.

| State | Meaning |
| --- | --- |
| `queued` | Persisted and waiting for a worker. |
| `running` | The shared dispatcher is executing the command. |
| `completed` | The original command returned a result envelope. Inspect that result to determine its actual effect. |
| `failed` | The original command returned an error, or job execution/storage failed. |
| `cancelled` | Queued work was cancelled before execution. |
| `interrupted` | A previous process stopped before recording a final outcome. Work is not replayed. |

`outcomeKnown` is false when process loss or an unexpected execution failure leaves the effect unknown. A completed command can itself report unavailable, submitted, pending or permission-required state. Job completion does not strengthen that claim.

## Live output tail (0.105.0)

While a job is `queued` or `running`, `jobStatus` also returns
a live tail of its captured output: `stdoutTail` (the newest
8 KiB, UTF-8 rune-safe), `stdoutTailTruncated`,
`stdoutTotalBytes` and `lastOutputAtMs`. This applies to
commands that stream output (shell backends, Termux); other
commands report an empty tail. Redaction runs over a 10 KiB
window before the 8 KiB slice, so a secret split across the
slice boundary does not leak its tail. On a Play-build Termux
install the tail is unavailable and the result says so
(`tailUnsupportedOnPlayTermux`); the run_command Termux variant
streams normally. The tail is actor-scoped like the rest of
`jobStatus`: another caller's job is not readable. At terminal
state the final redacted tail is snapshotted into the persisted
record (the 1 MiB record cap wins; a dropped tail is reported
as `stdoutTailDropped: "record_capacity"`), so the last output
survives process restart with the record.

## Cancellation and recovery

`jobCancel` cancels queued work or requests interruption of a running worker; for shell/Termux jobs it first destroys the registered child process (`destroy()`, then `destroyForcibly()`) so a blocking child cannot outlive the cancel. `cancellationRequested` remains visible. Android operations may already have caused effects, may ignore interruption or may finish concurrently. A cancellation request never rolls back effects. Poll the final result before deciding whether to retry.

Records survive transport disconnects, launcher recreation and process restart. On startup, retained queued/running work becomes `interrupted` with unknown outcome. Automatic replay would duplicate non-idempotent actions, so the caller must inspect the external effect and explicitly submit any replacement work.

Shell and `appAction(forceStop)` jobs are gated against the Root/Shizuku gates at submission **and** at execution under the originating actor's full lineage. Cancelling a running Root shell job kills its tracked `setsid` root process group (`killOwnRootGroup`). When the owner turns Root off (or resets the Root gate), queued and running Root and scoped App-shell jobs are cancelled, and stored result text (`output`, `events`) and `stdoutTail` on finished Root-route jobs are scrubbed from memory and disk (`outputDropped: true`, `outputDroppedReason: "root_gate_disabled"`). If a scrubbed job record cannot be saved, the job file is deleted so unscrubbed output cannot survive on disk; any unscrubbed Root job left on disk after a crash is also scrubbed on job-store initialization, and `jobStatus` withholds Root output whenever Root is off. Owner App-route jobs are left untouched.

Job commands cannot enqueue other job commands, mutate remote authentication, or run `taskerPersist` (the owner-visible Tasker editor exit cannot run as a background job). Arguments and results are kept in app-private storage and excluded from operation logs. Requests still use the existing authentication and safe-mode rules. Permissions are checked when work executes. Set `autoRequestPermissions` on the nested command, or inherit it from `jobStart`, to request owner review. Granting permission does not retry a failed job automatically.

Malformed or oversized retained records fail job initialization with `job_storage_invalid`. Repeated calls keep failing rather than exposing a partial record set. Removing or repairing the damaged app-private record allows a later initialization attempt; this does not replay interrupted work.
