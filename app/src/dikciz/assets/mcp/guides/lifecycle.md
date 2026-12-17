# Lifecycle: health, update check, NAS backup, sync, tokens

Tools: `dikciz_lifecycle_status`, `dikciz_update_check`,
`dikciz_packages_watch`, `dikciz_nas_backup_run`,
`dikciz_config_sync_status`, `dikciz_config_sync_publish`,
`dikciz_config_sync_apply`, `dikciz_token_lifecycle`,
`dikciz_listener_heal`. Administration
(`dikciz_lifecycle_get`/`dikciz_lifecycle_update`) is owner-only;
targets, sources, schedules, passphrases and reaffirmation are
phone-only (Settings → Automation → Lifecycle). Never ask the
owner to paste a target password, heartbeat token or backup
passphrase into a command to "configure" it — that configuration
happens on the phone. A caller passphrase is only for one manual
backup/sync run.

## Health first

Call `dikciz_lifecycle_status` (or owner `dikciz_capabilities`,
which carries `health`). `health.degraded=true` means the
crash-loop guard latched after repeated listener heals: report
`lastError`, then `dikciz_listener_heal` once (explicit grant) and
re-check status. Do not loop heal calls.

## Update check is check-only

`dikciz_update_check` reads the owner-configured GitHub releases
API or manifest and returns current/latest/`updateAvailable`/
`releaseUrl`/`apkSha256`. It never downloads or installs. If an
update is available, give the owner the release URL and digest;
installing is their download plus the existing `apkInstall` flow
with digest verification and Android confirmation.

## NAS backup

`dikciz_nas_backup_run` with `dryRun=true` first when unsure:
validates target/passphrase without writing. A real run returns
`state=verified` only after sha256 read-back;
`uploaded_unverified` means the write landed but read-back did
not verify — say so plainly, do not claim a verified backup.
Retention deletes only exact generated bundle names at the
target, newest by embedded timestamp kept.

## Config sync: CAS, never merge

1. `dikciz_config_sync_status` — read `localRevision`,
   `baseRevision`, `remote.revision`, `relationship`. Revisions
   cover the whole archive, not only `config.json`.
2. Publish: `dikciz_config_sync_publish` with
   `expectedLocalRevision` and `expectedRemoteRevision`
   (`"none"` if `remote` is null). Apply:
   `dikciz_config_sync_apply` with the same pair plus
   `confirm=true`.
3. `config_sync_conflict` means state moved or diverged. Re-read
   status and report the relationship; do not retry with fresh
   CAS values blindly and never use `force` unless the owner
   explicitly chooses that side (force is owner-only anyway).
   There is no automatic merge.
4. After apply, synced scripts/policies/playbooks are inactive
   unless the owner activated them. Report `undoId` so the owner
   can roll back the configuration document.

## Token lifecycle, downgrade recipe

`dikciz_token_lifecycle action=status` shows expiry,
rotation-due, lineage and dormant suspension for visible tokens.
`action=pruneExpired` revokes expired tokens you may administer
and reports orphaned descendants (effectively disabled, not
deleted).

Downgrading from owner-password-over-network to a scoped token:

1. As owner, `dikciz_remote_tokens action=catalog` and pick only
   the grants this client needs.
2. `action=create` with a name, those grants, an `expiresAt` and a
   `requestsPerMinute` cap. The secret is shown once — store it in
   the client's credential store, never in prompts or files.
3. Reconnect as the scoped token; verify `dikciz_capabilities`
   and the tool list show only the intended surface, and that a
   denied operation really denies.
4. Stop using the owner password remotely. Keep it for phone-side
   administration and break-glass only.
5. Rotate on the token-policy cadence (`action=rotate`, self-only
   for scoped tokens; new secret shown once, old invalid
   immediately) and prune expired tokens with
   `dikciz_token_lifecycle action=pruneExpired`.

Dormant suspension: `lifecycle_grant_suspended` means the grant
(or its token lineage) predates lifecycle configuration. Only
owner reaffirmation on the phone clears it; minting a child token
does not route around it.
