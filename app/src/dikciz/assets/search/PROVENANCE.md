# app-aliases.json provenance

Static catalog aliases for Tier 2.5 search (P5b Add 6),
provenance-audited in AN-PR1a (E6 adjudication window
2026-12-24 §1). `catalogVersion 1.0.0`, 572 packages,
schema version 1.

**Confirmed means: the ID appears in at least one of these
lists. It does not mean that the app is available today or
that the words fit.**

## What changed in AN-PR1a

The catalog held 852 packages of unknown origin. Each ID was
matched exactly (case-sensitive) against five public lists
(S1–S5 below, Wikidata split into P3418/P3597). 491 were
confirmed as-is. 81 unconfirmed IDs were wrong IDs for a real
app and were corrected to the confirmed ID under the strict
step-2c rules (unique candidate, listed name matches, shared
maker/product segment); only the ID changed, words and other
fields are unchanged. The `com.slack` / `com.Slack`
case-duplicate was resolved by deleting `com.slack` and
keeping `com.Slack` exactly as it was. The remaining 279
unconfirmed packages were removed (280 removed in total
against 852). Four correction candidates were rejected in
review and removed instead: `com.transmission.app`,
`com.samsung.android.app.camera`, `com.blue.mail`,
`com.chime.app`.

Crowding (step 4): on the fixed 200-app phone in
`app/src/testDikcizDebug/resources/alias-crowding-phone-v1.json`
(core-124 plus 76 drawn with seed 20261223), the terms
`security` (20 rows) and `messaging` (17 rows) each brought
more than 15 catalog rows, so both words were taken out of
the catalog altogether. They remain in the controlled
vocabulary. No entry was emptied by this.

Dead vocabulary terms (in `controlledVocabulary`, carried by
no entry): `monitor`, `screenshot` (already unused before
AN-PR1a), plus `security` and `messaging` after the crowding
removal. No product text may use them as an example.

The per-package source record, the 81 corrections and every
source's URL, commit or timestamp, licence and SHA-256 are in
`app/src/testDikcizDebug/resources/alias-provenance-ids-v1.json`;
`python3 scripts/check-alias-provenance.py` enforces it,
including the crowding limit. Only package IDs (facts) were
taken from the lists, and only IDs already in the catalog or
reached by a step-2c correction. No icon, app name,
description or raw download is in this repo.

## Sources

| Source | List | Licence |
|---|---|---|
| S1-fdroid | F-Droid `index-v2.json` | Index generated from fdroiddata metadata (AGPL-3.0 repo) plus per-app metadata under their own licences; no licence grant on the index file itself found |
| S2a-wikidata-P3418 | Wikidata property P3418 (Google Play Store app ID) | CC0 1.0 |
| S2b-wikidata-P3597 | Wikidata property P3597 (F-Droid package) | CC0 1.0 |
| S3-lawnicons | Lawnicons `app/assets/appfilter.xml` | Apache-2.0 |
| S4-arcticons | Arcticons `newicons/appfilter.xml` | GPL-3.0 (code); CC BY-SA 4.0 (icons) |
| S5-uadng | Universal Android Debloater NG `resources/assets/uad_lists.json` | GPL-3.0 |

Pinned commits, download timestamps and SHA-256 hashes are in
the provenance JSON above. One list is enough: what this
guards against is an ID a language model made up, and none of
the five lists was made that way. A real app that none of the
five knows is lost from the catalog; a user can still give it
a name of their own. There is no sixth list.

## Original catalog

- **Curated seed (GPL-3.0, this project)**: package IDs of
  widely known consumer, F-Droid/OSS and OEM apps across ~40
  domains, authored for this catalog. AN-PR1a audited those
  IDs; it added no entry and no word.
- **Factual former names** (`kind: "rebrand"`, at most 2 per
  package): `bard`, `google mail`, `hbo max`, `twitter`.
  These are factual identifiers, not copied prose.

No Google Play Store pages or rankings were scraped, no
CC-BY-SA prose was copied, and no app-popularity data is
encoded: ordering inside Tier 2.5 is alias quality, then the
user's own frecency/priors, then neutral alphabetical.

## Curation rules

- Domain alias terms come only from the checked-in
  `controlledVocabulary` (118 canonical functional terms);
  `scripts/check-app-aliases.py` enforces this, the 500..900
  package band, <= 8 aliases / <= 2 rebrands per package, the
  binding short-alias allowlist (`ai`, `pw`, `tv`, `qr`), the
  size budget (<= 150 KB target, 256 KB hard cap), strict
  package-name shape, and no two IDs differing only in case.
- A new or changed package ID needs a provenance source in
  `alias-provenance-ids-v1.json` in the same change;
  `scripts/check-alias-provenance.py` fails otherwise.
- Unknown or stale package IDs fail silently: the loader
  prunes to installed packages, and unlisted apps keep
  literal-only search behavior.
- Refresh path: edit this asset in a PR per release, run
  both check scripts, and re-run the search eval gate (full
  catalog over core-512 garbage).
