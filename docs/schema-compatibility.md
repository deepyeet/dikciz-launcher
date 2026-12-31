---
title: "Schema compatibility"
description: "Frozen configuration namespaces across releases, additive sibling namespaces, and what upgrade, undo, restore and downgrade each preserve."
permalink: /schema-compatibility/
---

# Schema compatibility

The configuration document is strict: a namespace a build knows rejects unknown keys, so growing a known namespace would make older builds quarantine it on downgrade. New settings therefore land in new sibling namespaces under `launcher`, which older builds copy verbatim and ignore. This page freezes that contract; the `Schema0115DowngradeCompatTest`, `Schema0116DowngradeCompatTest`, `Schema0117DowngradeCompatTest` and `Schema0118DowngradeCompatTest` unit tests pin the exact key sets.

## Frozen strict namespaces

These namespaces must never gain keys. A new setting that belongs to one of them goes in a new sibling namespace instead.

| Namespace | Frozen at | Notes |
|---|---|---|
| `launcher.drawer` | 0.115 | `layout`, `openKeyboard`, `showSuggestions`, `searchHidden` only. Back behaviour is not here. |
| `launcher.categories` | 0.115 | Category list shape unchanged. |
| `launcher.frecency` | 0.117 | Ranking weights (including `notification` and `burst`) and the freeze window live inside this frozen shape. |
| `launcher.chrome` | 0.117 | Dock and chrome options. |
| `launcher.gestures` | 0.117 | `version` and `mappings`. |
| `launcher.searchProviders` | 0.117 | `version` and `providers`. |
| `launcher.profiles` | 0.117 | `version`, `activeProfileId`, `profiles`. |
| `launcher.appearance` | 0.117 | Mode, motion, haptics and icon options. |
| `launcher.categoryOrganization` | 0.116 | Browse mode, pins and dismissed suggestions. |
| `launcher.drawerOrganization` | 0.117 | Presentation, axis, sort, order, filter mode and negative pins. |

## Additive sibling namespaces

Each of these is copied verbatim by builds that predate it, and omitted entirely while it holds only defaults, so an untouched configuration stays byte-identical.

| Namespace | Added | Downgrade behaviour |
|---|---|---|
| `launcher.categoryOrganization` | 0.116 | 0.115 keeps it verbatim; grouped browsing is ignored there. |
| `launcher.drawerOrganization` | 0.117 | 0.115-0.116 keep it verbatim; drawer organisation falls back to alphabetical/custom. |
| `launcher.smartDefaults` | 0.118 | 0.115-0.117 keep the stamp verbatim; no migration runs there. |
| `launcher.drawerNavigation` | 0.119 | 0.115-0.118 keep it verbatim; Back/swipe uses that build's behaviour. Absent means one-press exit at the drawer top. |
| `launcher.embeddingStudent` | unreleased | 0.115-0.119 keep it verbatim and ignore it; similar-name suggestions are that build's behaviour (none). Absent means suggestions on. Sibling for the same frozen-namespace reason as `launcher.knownApps`; the smart-features stamp caveat there applies the same way. |
| `launcher.knownApps` | unreleased | 0.115-0.119 keep it verbatim and ignore it; known-apps filing is that build's behaviour. Absent means automatic filing on. It is a sibling because `launcher.drawerOrganization` is frozen: a new key there would quarantine the whole namespace on downgrade. If Turn on all smart features recorded turning it back on, the stamp names a switch older builds do not know, so they treat the stamp as malformed and show the smart-features offer; nothing else changes. |

## Upgrade, undo, restore, downgrade

- **Upgrade.** Absent namespaces mean the behaviour the older build had: no silent reshuffle, no re-migration. The one-time smart-defaults migration runs only when no `launcher.smartDefaults` stamp exists and this phone has never seen one; otherwise an offer card asks first.
- **Undo.** Journal undo and whole-document replace keep the current smart-defaults stamp and ignore one in the incoming document, so undo can never drop the stamp back to unstamped and re-trigger migration. Turn on all's Undo restores the exact stamp from before the confirmation (including no stamp, or a declined stamp), reverts only fields still holding the value it wrote, and refuses if the stamp changed since the confirmation.
- **Restore.** A full backup keeps its own stamp with the notice done; an unstamped backup gets an offer and changes nothing. Shared layouts never carry the stamp; they do carry `launcher.drawerNavigation`, and a shared layout from an older build without it imports as the one-press default.
- **Downgrade.** A populated document from a newer build loads on the older build with zero quarantined namespaces: frozen namespaces stay inside their frozen key sets, and newer siblings survive a read-modify-save cycle byte for byte. A corrupt namespace quarantines alone; the rest of the document still loads and the raw text is kept for repair.

## Verifying a downgrade

`scripts/emulator-upgrade-roundtrip.sh` is an opt-in, emulator-only harness (explicit `emulator-*` serial, never a physical device): it seeds a pre-stamp configuration, installs the new debug APK, checks the migration stamp and notice, undoes it, and, when `OLD_APK` points at an older debug APK, installs that over the top and checks the newer siblings survive. It refuses to start without enough free disk for the emulator.
