---
title: "Encrypted backup and restore"
description: "Create encrypted portable backups, preview contents and restore selected Frecency data while preserving destination remote authentication and ports."
permalink: /backups/
nav_order: 1
parent: "Operations"
---

# Encrypted backup and restore

Open **Frecency settings**, **Backup and restore**. Enter a passphrase of at least 12 characters and create a backup. Archives are stored in the `backups` folder of your home with the .dikciz-backup extension. For an install that uses shared storage that is `/sdcard/Frecency/backups`; copy an archive somewhere safe with the ordinary file tools. A new install keeps its home in private app storage, where other apps cannot reach those archives.

On a new install, **Restore a backup** on the welcome screen opens Android's file picker, so no file access is needed. Choose the archive and enter its passphrase. Cancelling writes nothing.

## What is included

A backup contains home configuration, page and widget documents and state, scripts, reusable HTML templates, themes, fonts, wallpapers, automation configuration. Every archive is encrypted. Archives written before the built-in chat was removed may contain a chat section; preview accepts and ignores it.

Remote passwords, access tokens, control listener settings, logs and unrelated operational databases are excluded. So are Power mode and the place this install keeps its home: a restore changes neither. The undo journal, audit database and keys, state snapshots, keep-awake leases and token lineage are private operational state and are likewise excluded from backups; restoring a backup never resurrects them. Custom-app runtime records are the explicit exception described below. A restore preserves the destination device's authentication and listener address/ports. Android permissions and special access are device settings and must be granted separately. Package installations are not backed up.

While broken saved items are quarantined (set aside, see
[configuration](configuration.md#quarantined-broken-saved-items)), backup
creation fails closed with `backup_quarantined_items_present` rather than
silently omitting them; fix or remove them on Home first. Preview still
works and reports `liveQuarantinedCount`. Restore over a quarantined home
is owner-only, archives the broken raw files first, and reports
`quarantinedDiscarded`; scoped tokens are denied with
`owner_required_to_discard_quarantine`.

Limits are 4096 public files, 2048 UTF-8 bytes per relative path, 32 MiB of public file data and 64 MiB encoded archive size. Large recordings can exceed those bounds. Backups fail explicitly rather than omitting files.

## Preview before replacing data

Follow the [illustrated backup workflow](screens.md#backups-and-recovery) from archive creation to the restore preview. Creating an archive does not replace the running setup. Preview is a separate validation step; only its Restore confirmation replaces data.

Select or enter an archive path, enter its passphrase and choose **Preview restore**. Preview checks encryption, file paths, checksums and configuration before showing counts. It stages plaintext privately, inaccessible through the ordinary file commands. Up to four previews can be staged; each expires after 15 minutes.

Cancel from the review screen to keep the current data. After you tap **Restore**, **Hide** closes the dialog while the operation continues. Reopen **Backup and restore** to see progress or the result while Frecency is still running.

Restore replaces the current home. Scripts remain disabled unless activation is explicitly selected. Imported pending or claimed app timers always become `needs_review` with reason `backup_restored`, even when activation is selected. Re-arm intended work explicitly after inspecting its state. Active alerts, WebViews, microphone/camera sessions and other native resources are not resumed. Removed bundled-app records are preserved so deleted bundles do not return automatically. No old tool call is replayed.

Archive format 2 originally included apps and assistant files; both sections are removed features (0.53/0.96) and are ignored on restore, with any existing directories left untouched. Format 1 archives remain readable. The restore writes matching public-file and app-runtime rollback data before its checkpoint, replaces app records transactionally, and uses a private atomic committed marker as its commit record. Recovery rolls back files and app runtime together if that marker was not committed; otherwise it retains the completed restore. App execution is serialized with snapshots and restore. A backup requested from an app callback fails with `backup_busy` rather than recursively backing up a changing state. On restart, the launcher and background service finish recovery before accepting the home. Other configuration readers stop while the checkpoint exists, preventing starter creation during partial file replacement. Starter identity is included so a restored custom home is preserved on later APK updates. Recovery failure remains an explicit error; it does not load partial configuration.

## Shared commands

| Command | Purpose |
| --- | --- |
| backupCreate | Create an encrypted archive. Requires passphrase. |
| backupsList | List retained archives with pagination. |
| backupPreview | Decrypt and validate path with passphrase. Returns previewId, sha256 and counts. |
| backupRestore | Replace data using previewId, its exact sha256 and confirm=true. activateAutomation defaults false. The previous configuration document is kept in the undo journal (partial scope: themes, fonts, wallpapers, widget-library files and custom-app runtime are not in the undo pre-image); the owner may pass allowWithoutUndo when the pre-image exceeds the journal cap. |

These operations use the shared HTTP, WebSocket, MCP and HTML command target. Remote clients need owner access or explicit backup operation grants from the [permission reference](token-permissions.md). A backup grant can expose private data, and restore can replace executable configuration. Create, preview and restore are hidden and blocked in read-only assistant mode because they write files or staging data. Listing is read-only. Inspect the installed schemas for exact bounds.

The archive format uses AES-256-GCM with a fresh 16-byte salt and 12-byte nonce, and PBKDF2-HMAC-SHA256 with 600,000 iterations. The passphrase is never saved. Losing it makes the archive unrecoverable.

## On the phone

<img src="images/operations/backups.png" alt="Backup and restore with a passphrase and a separate preview action." width="280">
