# app-aliases.json provenance

Static catalog aliases for Tier 2.5 search (P5b Add 6).
`catalogVersion 1.0.0`, 852 packages, schema version 1.

## Sources

- **Original in-repo curated seed (GPL-3.0, this project)**:
  package IDs of widely known consumer, F-Droid/OSS, and OEM
  apps across ~40 domains (AI assistants, VPN, 2FA, password
  managers, mail, maps/transit, browsers, music/podcasts,
  video, photos/camera, notes/calendar/tasks, weather,
  finance/banking, shopping, food, travel, books, news,
  social, messaging, health/fitness, education, dev,
  security, cloud/files, scanner, translate, games,
  utilities, launchers, keyboards, office, meetings, crypto,
  investing, sports, smart home, and system apps), authored
  for this catalog. The Fossify suite and the eval corpus
  `core-124` real apps carry explicit assignments.
- **Factual former/brand names** (`kind: "rebrand"`, at most
  2 per package): e.g. `bard` for Gemini, `twitter` for X,
  `hbo max` for Max, `google mail`/`k9`/`wechat`/`signal`/
  `wise`/`element`/`google meet`/`play store`/`google news`.
  These are factual identifiers, not copied prose.

No Google Play Store pages or rankings were scraped, no
CC-BY-SA prose was copied, and no app-popularity data is
encoded: ordering inside Tier 2.5 is alias quality, then
the user's own frecency/priors, then neutral alphabetical.

## Curation rules

- Domain alias terms come only from the checked-in
  `controlledVocabulary` (118 canonical functional terms);
  `scripts/check-app-aliases.py` enforces this, the
  500..900 package band, <= 8 aliases / <= 2 rebrands per
  package, the binding short-alias allowlist
  (`ai`, `pw`, `tv`, `qr`), and the size budget
  (<= 150 KB target, 256 KB hard cap).
- Unknown or stale package IDs fail silently: the loader
  prunes to installed packages, and unlisted apps keep
  literal-only search behavior.
- Refresh path: edit this asset in a PR per release, run
  `python3 scripts/check-app-aliases.py`, and re-run the
  search eval gate (full catalog over core-512 garbage).
  A future v1.1 distilled pipeline (OD-M13) may replace
  entries and populate `weight` confidences without a
  schema break.
