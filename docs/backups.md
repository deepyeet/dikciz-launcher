---
title: "Encrypted backup and restore"
description: "Create encrypted portable backups, preview contents and restore selected Frecency data while preserving destination remote authentication and ports."
permalink: /backups/
nav_order: 1
parent: "Operations"
---

# Encrypted backup and restore

Open **Frecency settings**, **Backup and restore**, **New backup**.

1. Choose what is in it: **Move to a new phone (full backup)** or **Share my layout (no history or personal data)**.
2. Type a password of at least 12 characters twice. **Show password** reveals what you typed. Nobody can recover this password: without it the backup cannot be opened.
3. Tap **Create encrypted backup**. Android then asks where to save a copy and suggests the name `Frecency <yyyy-MM-dd>.frecency-backup`. **Share** hands the same file to another app.

Frecency also keeps its own copy, listed under **Kept in Frecency** with the .dikciz-backup extension. Open a kept copy to restore it, save it again or share it. For an install that uses shared storage the copies are in `/sdcard/Frecency/backups`. A new install keeps its home in private app storage: those copies are removed together with Frecency, so save one somewhere else.

The list shows each copy's date, size, content and version. An archive is encrypted as a whole, so content and version are known only for a copy made on this install or opened here once with its password; any other shows its size and the date of the file.

From 30 days after the last backup, the **Backup and restore** group in settings says how many days ago it was. Frecency sends no notification about it.

## What is included

A backup contains home configuration, page and widget documents and state, scripts, reusable HTML templates, themes, fonts, wallpapers, automation configuration. Every archive is encrypted. Archives written before the built-in chat was removed may contain a chat section; preview accepts and ignores it.

Remote passwords, access tokens, control listener settings, logs and unrelated operational databases are excluded. So are Power mode, the place this install keeps its home, and how far its introduction got: a restore changes none of them. The undo journal, audit database and keys, state snapshots, keep-awake leases and token lineage are private operational state and are likewise excluded from backups; restoring a backup never resurrects them. Custom-app runtime records are the explicit exception described below. A restore preserves the destination device's authentication and listener address/ports. Android permissions and special access are device settings and must be granted separately. Package installations are not backed up.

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

Follow the [illustrated backup workflow](screens.md#backups-and-recovery) from archive creation to the restore. Creating an archive does not replace the running setup.

1. Choose the file first: **Restore from a file** opens Android's file picker, or open a copy kept in Frecency and tap **Restore**.
2. Enter its password and tap **Look inside**. A wrong password keeps the file chosen.
3. Read what is inside: when it was made, pages, apps and widgets, what restoring replaces, and what is missing on this phone. Go back to keep the current data.
4. Tap **Restore**. Only this replaces data.

**Look inside** checks encryption, file paths, checksums and configuration. It stages plaintext privately, inaccessible through the ordinary file commands. Up to four previews can be staged; each expires after 15 minutes.

A restore keeps running if you leave its screen. Reopen **Backup and restore** to see progress or the result while Frecency is still running. Afterwards **Set up again** lists what a backup cannot carry, each with a way to the right screen.

On a new install, **Restore a backup** on the welcome screen is the same flow and needs no file access. Going back writes nothing, and a finished restore completes the introduction. Restoring on an install that already has a home does not start the introduction again.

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

The archive format uses AES-256-GCM with a fresh 16-byte salt and 12-byte nonce, and PBKDF2-HMAC-SHA256 with 600,000 iterations. The password (`passphrase` in commands) is never saved. Losing it makes the archive unrecoverable.

## Comparing two backups

On a development machine, two archives can be compared without
printing their contents. The comparison decrypts both with the
password from the environment and reports only the names of
differing keys, never values:

```sh
read -rsp 'Backup password: ' FRECENCY_BACKUP_PASSWORD; echo
export FRECENCY_BACKUP_PASSWORD
FRECENCY_BACKUP_A=first.frecency-backup \
FRECENCY_BACKUP_B=second.frecency-backup \
FRECENCY_BACKUP_COMPARE_MODE=move \
make backup-compare
unset FRECENCY_BACKUP_PASSWORD
```

The password is read without echo so it stays out of shell
history and the command line. When the second archive has
a different password, read it the same way into
`FRECENCY_BACKUP_PASSWORD_B` and export it before running
the comparison; without it, both archives use
`FRECENCY_BACKUP_PASSWORD`. An unknown
`FRECENCY_BACKUP_COMPARE_MODE` is an error, not a silent
`move`.

`move` is strict: the second backup must equal the first
except creation time, archive id, source app, the re-enable
list, the omitted list and Android widget ids. Both archives
must first pass the same validation restore applies;
duplicate rows, a sha256 that does not match its bytes, and
unknown history names are refused, not compared. `week`
also allows launch-history files that still load through
their real schema and do not shrink by entry count (the
launch-event log may shrink only as cap rollover, with both
counts near its cap), and saved widget state. History that
appears from nowhere, an includes-history flip, category
order or duplicate changes, and category entries added
during the week are listed by name to confirm, as is every
other difference. The output names keys and file paths from
your own backup, so treat it as private.

## On the phone

<img src="images/operations/backups.png" alt="Backup and restore with New backup, Restore from a file and the copies kept in Frecency." width="280">

## Moving to the new app package

The moved app (`io.github.deepyeet.frecency`, built by the
`dikcizMoved` flavour) installs beside the old app
(`eu.psyb0t.dikciz.launcher`). Make a full backup in the old
app, then restore it in the new app from the welcome screen:
choose the file, enter the password, read the preview, restore.
The preview says when the backup came from the old app. The new
app keeps its home in private storage during the trial and does
not write to the old app folder (`/sdcard/Frecency`), so going
back stays safe. After the restore, **Set up again** lists what
to turn back on from the backup re-enable list, then the trial
rules: private storage, turn Power mode off in the old app and
remove its old Tailscale node before reusing its name here, keep
the old app installed for seven days, and set the new app as
Home last. If anything is wrong during the week, make the old
app Home again; its data is untouched.
