---
title: "Lifecycle"
description: "Self-healing listeners, self-update awareness, scheduled encrypted NAS backup, versioned config sync with CAS and conflict handling, and token lifecycle completion."
permalink: /lifecycle/
nav_order: 18
parent: "Remote control"
---

# Lifecycle: self-healing, update, backup/sync, tokens

T10 (0.50.0) closes the lifecycle tranche (design §12): listeners
heal themselves with a bounded crash-loop guard, Frecency can check
an owner-configured release source (check only — it never downloads
or installs), encrypted backups can run on a schedule to an
owner-configured NAS target, configuration syncs between devices as
a versioned encrypted bundle with mandatory CAS and explicit
conflict refusal, and token expiry/rotation/revoke/dormant
reaffirmation get one lifecycle surface.

Tool count 325 → 336 (11 new commands). No new Android permissions,
components or exported surfaces; merged total stays 27.

## Storage and trust shape

All lifecycle configuration is security-policy state in private
storage (`filesDir/control/lifecycle.json`), never in
`/sdcard/Dikciz` config, and excluded from backup, sync and undo.
Material configuration — update source, backup target, backup
passphrase, backup schedule, heartbeat, dormant reaffirmation,
reset — is **phone-only** (Settings → Automation → Lifecycle).
The owner token may read administration state and set only
`watchPackages` and `tokenPolicy` remotely. Explicit
`command.lifecycleGet`/`command.lifecycleUpdate` grants and the
`commandLifecycleAdmin` script bucket are inert.

Secrets (target password, heartbeat token, backup passphrase) are
stored only as Android-Keystore AES-GCM wrapped ciphertext
(device-bound) in that private file. Status surfaces report
configured booleans, never values. URLs must be https with no
userinfo or fragment; credentials never ride in a URL and are never
forwarded across a redirect (redirects are same-host https only,
at most 3, response bodies capped; a conditional manifest write
never follows a redirect at all).

Materially configuring a target/source/heartbeat/passphrase bumps
the dormant-grant epoch and clears reaffirmations: scoped tokens
created before that moment and scripts holding lifecycle buckets
are suspended for lifecycle commands until the owner reaffirms the
holder on the phone (`lifecycleUpdate reaffirmHolders`, or the
Lifecycle settings buttons). Suspension follows token lineage: a
token minted after the epoch by a pre-epoch parent is the same
dormant holder and suspends (and is listed) until the owner
reaffirms it or its pre-epoch chain, so a suspended holder cannot
launder its grant through a freshly minted child. Suspended
holders are listed in `lifecycleGet` and owner `lifecycleStatus`.

A corrupt lifecycle file fails closed: nothing is configured, no
schedule runs, and lifecycle commands refuse until a phone reset.
State is round-trip validated (`parse(toDocument(state))` must
reproduce it) before it is persisted or cached, so an update or
bookkeeping record the reload parser would reject is refused or
dropped instead of being written and corrupting the file. The
reaffirmed-holder cap (256) is cumulative across patches.

## Self-healing listeners

The existing watchdog poll now publishes health
(`DikcizLifecycleHealth`): per-listener listening state and ports,
last check, restart count, last error, degraded flag, config-loaded
and journal-writable state, and whether the configured listen
address is present on an interface. It surfaces in owner
`capabilities` (`health`) and in `lifecycleStatus` (scoped callers
see states and ports, never the listen address).

Healing rules:

- Accept-loop death or an unhealthy listener rebinds both control
  planes to the **configured** address/ports only. The bind is
  never widened (no `0.0.0.0` fallback) and the non-loopback
  auth interlock is unchanged. Address *configuration* remains
  phone-only.
- A network callback watches for the configured address returning
  (for example a tailnet IP reappearing): if it is present again
  while listeners are down or bound elsewhere, the watchdog
  rebinds to it.
- Crash-loop guard: five heals inside ten minutes latch a degraded
  state with a phone-visible notice instead of silent retry
  forever. `dikciz_listener_heal` (explicit grant) or the Lifecycle
  settings heal button clears the latch and retries explicitly.
- Optional heartbeat: owner-configured https POST of instance id,
  app version, health summary and audit chain head — no config, no
  content — with an optional bearer token (Keystore-wrapped).
  Default off. Alternatively, agents poll `lifecycleStatus` or
  `capabilities`.

## Self-update awareness

`dikciz_update_check` (explicit grant only; network egress)
compares the installed version against the owner-configured source:

- `github`: a GitHub releases API URL (for example
  `https://api.github.com/repos/<owner>/<repo>/releases/latest`);
  the tag, release URL and the first `.apk` asset's published
  `sha256:` digest are read.
- `manifest`: a JSON document
  `{version, versionCode?, releaseUrl?, apkSha256?, apkUrl?}`.

It returns `{currentVersion, latestVersion, updateAvailable,
releaseUrl, apkSha256, ...}` and records the result for
`lifecycleStatus`. **Check only**: nothing is downloaded or
installed, and no install-packages permission is chased. Download
the APK yourself, verify `apkSha256` when present, and install
through the existing `apkInstall` flow with Android confirmation.

An optional owner-set auto-check interval runs the same check from
the watchdog; default is manual only.

`dikciz_packages_watch` reports watched sideloaded packages:
installed state, version name/code, the baseline versionCode
recorded when the watch list was set, and `changedSinceBaseline`.
Play pending updates have no general API and are not scraped —
`pendingUpdateKnown` is honestly `false`; `packageChanged` journal
events fire on actual updates.

## Scheduled NAS backup

`dikciz_nas_backup_run` (explicit grant only; `dryRun=true`
validates without writing) creates the existing AES-256-GCM backup
archive (PBKDF2 600k; remote credentials, listener settings and
private lifecycle state excluded) and writes it to the
owner-configured target:

- **Folder**: an absolute path under shared storage, outside the
  Frecency config tree (backups of backups and sync loops are
  refused), with symlink components refused. Point it at a
  Syncthing/Drive-synced folder for zero new network code.
- **HTTPS**: PUT to `<baseUrl>/<name>` (WebDAV-shaped), optional
  username/password (phone-entered, Keystore-wrapped). Retention
  listing is best-effort WebDAV PROPFIND; when listing is
  unavailable retention deletes nothing rather than guessing.

The run verifies by sha256 read-back (`verified`, or
`uploaded_unverified` when read-back fails — never claimed as
verified), then applies retention: only files matching the exact
generated bundle pattern (`frecency-backup-<device>-<timestamp>-
<sha>.dikciz-backup`) inside the target are deleted, newest N by
embedded timestamp kept across devices, and the just-written
bundle is never pruned by its own run. Foreign files that merely
share the prefix are never deleted.

Scheduled runs need the passphrase opt-in: the owner enters it once
on the phone and it is stored Keystore-wrapped (device-bound; the
archive stays passphrase-protected off-device). That trades
device-compromise resistance for automation — anyone who can use
the unlocked device's Keystore through Frecency can produce
backups, though reading them still needs the passphrase. A caller
may instead supply a passphrase for a single manual run. The
passphrase is never stored in config.

The scheduler runs from the watchdog poll: at most one due backup
per tick, failures recorded in schedule state and pushed out to
the next interval (no retry storm). A dead process runs nothing;
overdue work catches up once on next start. There is no exact-alarm
guarantee.

## Config sync

Sync reuses the backup archive as the transport unit (config
document plus referenced public tree; device-private state —
tokens, ports, bridge/policy/lifecycle state — never syncs) plus a
versioned manifest at the same target:
`frecency-sync-manifest.json` with
`{version, deviceId, revision, parentRevision, createdAt,
bundleName, bundleSha256, bundleBytes}`, where `revision` is the
archive revision: structural configuration plus every archived
file's path/sha256 and the custom-app install records, with
runtime churn (selected page, script/widget/app state, timers)
excluded. A theme, script, automation, assistant or app change
that leaves `config.json` untouched therefore still moves the
revision. The revision published with a bundle is derived from
the exact snapshot inside that bundle. (0.50.1 changed this
semantics from the configuration-only structural revision: a
base/manifest recorded by 0.50.0 reads as diverged/unknown until
one owner-forced publish or apply re-bases it.)

- `dikciz_config_sync_status` reports local revision, base
  revision (last published/applied on this device), the remote
  manifest when readable, and the relationship: `in_sync`,
  `ahead`, `behind`, `diverged`, `unknown_base`, `no_remote`.
- `dikciz_config_sync_publish` (explicit grant) requires mandatory
  CAS — `expectedLocalRevision` and `expectedRemoteRevision`
  (`"none"` when no manifest exists) from a fresh status read.
  The bundle is written and read-back-verified before the manifest
  replaces the head pointer, so a crash leaves the old manifest
  pointing at its intact bundle. The remote manifest is rechecked
  immediately before the manifest write (archive creation and
  upload are slow; another device publishing in that window must
  not be silently overwritten), the https manifest PUT is
  conditional (`If-Match` with a strong recheck ETag, or
  `If-None-Match: *` when no manifest existed), and the head is
  verified after the write: a lost folder race reports
  `config_sync_conflict`, never success (`supersededByRemote`
  marks the in-order case where a newer publish already built on
  this one). A weak (`W/"..."`), malformed or absent ETag cannot
  ride `If-Match` — weak validators never satisfy strong
  comparison — so those servers get an unconditional PUT bounded
  by the recheck and post-write verification, as a folder target
  does. A redirect answer to a conditional PUT fails closed
  rather than stripping the validators and replaying
  unconditional; point the target at the final URL. Retention
  after publish re-reads the head manifest immediately before
  pruning, keeps the current head bundle, re-checks the head
  before each delete on either target kind (an https re-check
  is a manifest GET; if the head cannot be read, pruning stops
  rather than deleting blind), and re-verifies the head
  afterwards, including that its bundle is still present where
  a listing is available (folder listing, or https PROPFIND
  when the server supports it). That narrows the race with a
  concurrent publish whose clock is behind — its bundle sorts
  as prunable — but does not close it: the head can still move
  between a re-check and its delete, or after the final check,
  and an unavailable https listing proves nothing either way,
  so a pruned or dangling head is reported as a conflict when
  detected, not excluded by construction. The manifest a
  publish writes is validated against the same strict rules
  before anything is written (canonical UUID `deviceId` — the
  stored id is canonicalised on load — `sha256:<64 hex>`
  revisions, exact generated bundle name for that device/hash;
  a recorded base that is not a sha256 revision becomes an
  empty `parentRevision` rather than a head no reader
  accepts), because those fields are recorded into private
  state. Publishing over
  `diverged`, `behind` or `unknown_base` remote state refuses
  unless `force=true` from the owner.
- `dikciz_config_sync_apply` (explicit grant, `confirm=true`)
  requires the same CAS pair, verifies bundle sha256/size against
  the manifest and the staged archive revision against the
  manifest revision, rechecks the remote head immediately before
  restore (a bundle the head has moved past is never applied),
  rechecks local CAS inside the restore's canonical
  backup → custom-app → configuration lock order, then restores
  with rollback recovery and an undo-journal entry. Applying over `diverged`,
  `ahead` or `unknown_base` local state refuses unless
  `force=true` from the owner. Destination auth, ports and
  private state are preserved; synced executable config (scripts,
  policies, playbooks, custom apps) arrives **inactive** unless
  the owner passes `activateAutomation=true` — a sync can neither
  enable a bridge nor weaken policy on the receiving device.

There is no automatic merge in v1: `diverged` is a conflict the
owner resolves by choosing a side (publish or apply with force;
the undo journal keeps the overwritten configuration document).
Three-way merge by stable page/widget ID is future work.

## Token lifecycle completion

`dikciz_token_lifecycle` (explicit per-action grants only):

- `action=status` lists visible tokens (owner: all; scoped: self
  and descendants) with lifecycle state (`active`,
  `expiring_soon`, `expired`, `disabled`, `effectively_disabled`,
  `lineage_missing`, `rotation_due`), days to expiry, credential
  age (from creation or last recorded rotation), rotation-due
  against the owner token policy, last used, parent lineage and
  dormant suspension. Rotation times are recorded in private
  lifecycle state when `remoteTokens rotate` runs; the strict
  token record format is unchanged.
- `action=pruneExpired` revokes expired tokens the caller may
  administer (owner/phone: all expired; scoped: expired
  descendants only; optional `ids` subset) and reports orphaned
  descendants, which become effectively disabled exactly as with
  an ordinary revoke — never silently deleted.

Expiry remains enforced at authentication; rotation stays
`remoteTokens action=rotate` (new secret shown once, old secret
invalid immediately, self-only for non-owners); revoke stays
`remoteTokens action=revoke`. Owner-over-network `capabilities`
now carries a hint to mint a scoped token and stop using the owner
password remotely; the downgrade recipe is in the token-lifecycle
MCP guide.

## Grants (G1)

One new bundle: `lifecycle.read` (`lifecycleStatus`,
`packagesWatch`, `configSyncStatus`). Update check, NAS backup,
sync publish/apply, listener heal and token lifecycle are
explicit-grant only; administration is owner-only. Script buckets:
`commandLifecycle.read`, `commandLifecycle.run`,
`commandTokenLifecycle` (classification bucket; the handler
itself accepts owner/token callers only, so scripts cannot
enumerate or prune credentials), and inert
`commandLifecycleAdmin`.
Existing bundles, script buckets, `BASE_TOOLS` and schemas gain
nothing. Policy family: `lifecycle` (token lifecycle rides the
existing `tokens` family). Widgets and custom apps are denied
every lifecycle cell.

Downgrade: older builds ignore the private lifecycle file and the
target bundles/manifest; re-upgrade finds configuration, epoch and
sync base intact. Backup/sync archives are the unchanged backup
format and restore on older builds through the ordinary preview
flow.
