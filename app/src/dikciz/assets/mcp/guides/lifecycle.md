# Token lifecycle and listener health

Tools: `frecency_lifecycle_status`, `frecency_token_lifecycle`,
`frecency_listener_heal`. Token policy, reaffirmation and reset are
phone-only (Settings, Automation, Token lifecycle). Update check,
NAS backup, config sync and packages-watch were removed in 0.53.0;
there are no tools for them.

## Health first

Call `frecency_lifecycle_status` (or owner `frecency_capabilities`
for `health`). `health.degraded=true` means the crash-loop guard
latched: report `lastError`, call `frecency_listener_heal` once
(explicit grant), re-check. Do not loop heal calls.

## Token lifecycle, downgrade recipe

`frecency_token_lifecycle action=status` shows expiry,
rotation-due, lineage and dormant suspension for visible tokens.
`action=pruneExpired` revokes expired tokens you may administer
and reports orphaned descendants (effectively disabled, not
deleted).

Downgrading from owner-password-over-network to a scoped token:

1. As owner, `frecency_remote_tokens action=catalog`; pick only the
   grants this client needs.
2. `action=create` with a name, those grants, `expiresAt` and a
   `requestsPerMinute` cap. The secret is shown once: store it in
   the client's credential store, never in prompts or files.
3. Reconnect as the scoped token; verify `frecency_capabilities`
   and the tool list show only the intended surface, and that a
   denied operation really denies.
4. Stop using the owner password remotely. Keep it for phone-side
   administration and break-glass only.
5. Rotate on the token-policy cadence (`action=rotate`, self-only
   for scoped tokens; new secret shown once, old invalid
   immediately) and prune expired tokens with
   `frecency_token_lifecycle action=pruneExpired`.

Dormant suspension: `lifecycle_grant_suspended` means the grant
(or its lineage) predates lifecycle configuration. Only owner
reaffirmation on the phone clears it; a child token does not
route around it.
