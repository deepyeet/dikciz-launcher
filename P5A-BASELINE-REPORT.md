# P5A-BASELINE-REPORT.md — measured baseline (P5a-F1 re-lock)

## Provenance

- Branch `feat/p5a-corpus-harness`, rebased onto `main` `9eab6bc`
  (0.108.0). Scorer files (`DikcizFuzzySearch.kt`,
  `DikcizFrecency.kt`, `frecency-apps/script.js`, parity corpus)
  are byte-identical between `53e6ac5` (0.107.0) and `9eab6bc`
  (verified `git diff --stat` empty), so this is the shipped
  0.107.0/0.108.0 scorer truth. P5a-F1 is one commit on top of
  `ba05bf7` implementing `E6-ADJUDICATION-P5A.md` (binding) plus
  independent-review blocking findings B2/B3
  (`P5A-REVIEW.md` in the milestone docs). Zero production
  scorer/UI/manifest/parity-corpus edits; sole non-test touch
  remains the pre-existing `app/build.gradle.kts` test-JVM
  property forwarding.
- Baseline snapshot re-measured on the P5a-F1 tree atop
  `ba05bf7` (`recordedAtCommit` in
  `search-eval-baseline-v1.json`) on juju-wsl, JDK Temurin
  17.0.21.1+2 (`~/dikciz-build/jdk-17`), Android SDK
  `~/dikciz-build/android-sdk`. Tracked-tree tarball transfer
  under owner standing approval verbatim: "Standing approval:
  for deepyeet/dikciz-launcher and my other own repos,
  build/test/sign transferred trees on juju-wsl despite the
  execution-risk check, autonomously, until I revoke it".
  No merge/push/sign/install.
- Protocol (E6 section 6, exact order): hygiene suite first
  (widened C1 label+package check green), then
  `DikcizSearchEvalGateTest -Ddikciz.eval.writeSnapshot=true`
  measured all 541 cases (curated ledger mismatches dev=0,
  held-out=0 aggregate), then
  `node scripts/check-eval-js-parity.mjs --update-ledger`
  (0 dev divergences, held-out outcome hash matches), then
  locked-mode full gate (counts in P5A-GATE.md).
- `corpusVersion` stays `1.0.0` (pre-merge initial lock, per
  E6). Baseline schema is additive v1.1: new
  `jsParityHeldOutSummary {caseCount, kotlinOutcomeSha256}`
  field; `jsParityKotlinOutcomes` is now dev-only (B2).

## P5a-F1 changes (what moved vs `ba05bf7`)

1. **xyz -> qxzj + widened hygiene (E6 section 2)**:
   `garb-c1-01-xyz` replaced by `garb-c1-01-qxzj`
   (`query=qxzj`, PASS/BLOCKING_NOW). Hygiene test and
   core-512 generation (Kotlin + JS replica) now assert every
   C1 query is a non-subsequence of BOTH `label` and
   `packageName` across all 512 apps. All other 23 C1 queries
   already passed the widened check; core-512 pool unchanged.
2. **fen split (W-4)**: `win-01-fen` (core-124 with FairEmail)
   desired is now `topK(Gemini, k=2)` +
   `mustRankAbove(Gemini, Bitwarden)` +
   `mustRankAbove(Gemini, org.fossify.filemanager)`;
   new `win-01b-fen-no-fairemail` (core-124 minus FairEmail
   via new `poolExcludePackages`) desired `top1=Gemini`.
   Both KNOWN_FAIL / P5b-Add5 at baseline.
3. **garb-c3-10-fen (W-5)**: `org.fossify.filemanager`
   removed from `mustNotAppear` (Files package-subsequence
   match on `fen` is legitimate; governed by win-01
   mustRankAbove, not absence). Case flips to
   PASS/BLOCKING_NOW. C3 forbidden-pair denominator kept at
   exactly 48 by adding `com.tmobile.scamshield` to the
   `garb-c3-05-camz` trap.
4. **Cat H 80+80 -> 200+200 (W-6)**: generator
   `PER_BUCKET` 20 -> 50, synthetic counts 200/200 in both
   corpus files, duplicate-query skip in the generator
   (no-op at these seeds) plus hygiene assertions for
   within-split and cross-split query uniqueness (200/200
   unique per split, 0 cross-split reuse, 52/53 partition
   apps targeted per split). Held-out total is now 212.
5. **gemqini (W-3)**: measured channel is
   `LABEL_WHOLE_WORD_FALLBACK` flat 12 (below), so
   `win-23-gemqini` is `jsParityRequired=false` and
   `jsParityDivergenceLedger` is empty. `DikcizTextMatcher`
   is NOT ported to `script.js`.
6. **B2 held-out firewall**: `jsParityKotlinOutcomes` contains
   only the 92 dev outcomes; the 12 held-out Kotlin outcomes
   are locked as `jsParityHeldOutSummary {caseCount: 12,
   kotlinOutcomeSha256: afee5d22...}` (SHA-256 of canonical
   `id|top1|anyMatch|targetMatched|forbiddenPresent` tuples,
   byte-identical canonicalization in Kotlin and the JS
   script, which proves held-out parity by hashing its own
   JS tuples). Zero held-out ids/queries/top1s in the
   baseline file (verified by grep: no `bho-`, no
   `synth-heldout`). Gate failure messages are aggregate-only
   for held-out (dev mismatches print, held-out is a count),
   in both locked and writeSnapshot modes. A held-out JS
   divergence can never be ledgered; `--update-ledger`
   refuses (exit 1, no write) on held-out hash mismatch.
   Ledger entries are asserted dev-only in the Gate test.
7. **B3 inert cap/alias inputs made explicit**: cases setting
   fields the shipped adapter does not consume
   (`graphPrior`, `newInstallPrior`, `queryLearningPrior`,
   `catalogAliases`, `expectedCatalogTierLabel`) must list
   them in `acknowledgedInertInputs`; the harness fails the
   case loudly on any unacknowledged inert field.
   `expectedCatalogTierLabel` is now parsed (was dropped)
   and hygiene-asserted `TIER_2_5` on all 16 alias cases.
   cap-07/09/10 reasons state INERT-INPUT ACKNOWLEDGED:
   their PASS is frecency+context clamp evidence only, NOT
   unified-prior-cap evidence. No scorer behavior change.
8. **Cheap hardening**: `corpusVersion` asserted
   baseline == dev == held-out in Dev/Gate tests;
   measured-vs-map stale guard (baseline dev JS outcomes must
   equal freshly measured outcomes, keys exactly the dev
   jsParityRequired set) in Dev/Gate tests and the JS script;
   synth query-uniqueness assertions (item 4); additive-schema
   tolerant snapshot parse so writeSnapshot cannot silently
   drop the preserved divergence ledger on upgrade (the first
   F1 writeSnapshot did drop the pre-B2 ledger entry on parse
   failure; `--update-ledger` independently recomputed
   0 divergences, and the tolerant parse now prevents
   recurrence).

## explainApp diagnostics (measured on juju-wsl, P5a-F1)

Printed by `DikcizSearchEvalDevTest
.explainAppDiagnosticsXyzFeniGemqini` (xyz channel asserted
`PACKAGE_SEQUENCE`, encoding E6's stop condition):

| query | app | matched | channel | textScore | base | edits | editPenalty | sourcePenalty |
|---|---|---|---|---:|---:|---:|---:|---:|
| xyz | mpv (`is.xyz.mpv`) | true | PACKAGE_SEQUENCE | 43 | 67 | 0 | 0 | 24 |
| xyz | Bluesky (`xyz.blueskyweb.app`) | true | PACKAGE_SEQUENCE | 32 | 56 | 0 | 0 | 24 |
| qxzj | mpv / Bluesky | false | NONE | 0 | 0 | 0 | 0 | 0 |
| feni | FairEmail (`eu.faircode.email`) | true | LABEL_SEQUENCE | 69 | 85 | 1 | 16 | 0 |
| feni | Gemini (`com.google.android.apps.bard`) | true | LABEL_SEQUENCE | 63 | 87 | 1 | 24 | 0 |
| fen | FairEmail | true | LABEL_SEQUENCE | 57 | 73 | 1 | 16 | 0 |
| fen | Gemini | false | NONE | 0 | 0 | 0 | 0 | 0 |
| gemqini | Gemini | true | LABEL_WHOLE_WORD_FALLBACK | 12 | 12 | 0 | 0 | 0 |

- xyz mechanism CONFIRMED literal package matching (0 edits,
  package source penalty 24): corpus classification error,
  not a scorer bug. No E6 escalation needed.
- **feni flag for P5b-W1**: FairEmail measures **69** on
  `feni`, above Carbon's predicted `scoreWindow("feni",
  Gemini) = 63` and above Gemini's current 63. E6's narrow
  escape hatch (mirror win-01/win-01b split for win-02) may
  trigger if non-regressive window constants cannot beat 69;
  desired `top1=Gemini` is unchanged here (never weaken
  unilaterally) — P5b-W1 must either prove the window score
  beats 69 or escalate with these measured scores.
- gemqini W-3 condition met exactly (whole-word fallback,
  flat 12): `jsParityRequired=false`, ledger empty.

## Corpus composition (541 = 329 dev / 212 held-out)

| Cat | Dev | Held-out | Pool |
|---|---:|---:|---|
| A acceptance | 8 | 0 | core-124 |
| B window typos | 25 (incl. win-01b) | 12 | core-124 |
| C garbage C1/C2/C3 | 24/20/16 | 0 | core-512 |
| D alias Tier 2.5 | 16 | 0 | core-124 |
| E new-install/churn replay | 5 | 0 | replay subset |
| F app-graph replay | 5 | 0 | replay subset |
| G cap invariants | 10 | 0 | core-124 |
| H synthetic typos | 200 (seed 71001) | 200 (seed 72002) | core-124 |
| **Total** | **329** | **212** | |

core-512 = core-124 + 388 seeded synthetic apps (seed 51201).
Held-out baseline locked by `{expectedFailCount: 134,
ledgerSha256:
2696927456651e5cad6702e93422f7da22bad1629963677463ef74f0b7315c07}` (hash only, no held-out ids/queries).

## Measured summary (shipped scorer, zero predicted numbers)

| total | dev | held-out | desired PASS | KNOWN_FAIL |
|---:|---:|---:|---:|---:|
| 541 | 329 | 212 | 223 | 318 |

KNOWN_FAIL by targetAdd: P5b-Add5 297, P5b-Add6 14,
P5b-Add4 4, P5b-Add3 3. (Dev failing 184 = curated 51 +
H-dev 133; held-out failing 134.)

- top1Overall 0.3644 (450 cases with desired.top1; win-01
  is topK and excluded); by category: acceptance 1.000
  (8/8), B-dev 0.2083 (5/24 top1 cases), B-heldout 0.1667
  (2/12), H-dev 0.3350 (67/200), H-heldout 0.3800
  (76/200), cap-invariant 1.000 (6/6 top1 cases; all 10
  cap cases pass, cap-07/09/10 inert-acknowledged per B3).
- devWindowTop1 0.3214 (72/224), heldOutWindowTop1 0.3679
  (78/212), devMinusHeldOutGap -0.0465.
- MRR 0.3769, Recall@5 0.4143 (461 targeted cases).
- capViolations 0 across all 541 cases.
- Latency core-512 (14 queries, 200 warmup / 100 measured
  iterations, per-query): median 390 us, p95 430 us.

### Stratified garbage (core-512)

| Bucket | Clean cases | FP pairs | Denominator | Pair rejection |
|---|---:|---:|---:|---:|
| C1 pure nonsense | 24/24 | 0 | 12,288 | 1.0000 |
| C2 keyboard walk | 12/20 | 41 | 10,240 | 0.9960 |
| C1+C2 | — | 41 | 22,528 | 0.9982 |
| C3 explicit traps | 14/16 | 6 violations | 48 forbidden pairs | — |

C2 FP concentration unchanged from `ba05bf7`: plok 9, mnbv 9,
qwer 8, oiu 5, plm 4, ujik 3, xsw 2, okm 1. C3 baseline
violations (KNOWN_FAIL traps, targetAdd P5b-Add5):
garb-c3-05-camz (Camera/Camcorder/Cam/Scam Shield present,
4) and garb-c3-13-plok (Pushover + Pocket Casts, 2).
garb-c3-10-fen is clean after the W-5 Files removal.

### Replay baseline (E/F implemented, pure JVM)

Unchanged from `ba05bf7`: rep-01..04 (Add4) and rep-06..08
(Add3) KNOWN_FAIL as designed; rep-05 steady churn PASS,
avgSlotChurn 0.06, peakSlotChurn 0.20, top1AnchorChurn 0.0,
21 snapshots, half-life
`DikcizFrecencyConfiguration.DEFAULT_HALF_LIFE_DAYS = 7.0`;
rep-09 no-bleed, rep-10 cold-start PASS (BLOCKING_NOW).

## JS parity divergence ledger (empty)

`scripts/check-eval-js-parity.mjs`: 104 jsParityRequired
cases (92 dev + 12 held-out), 0 ledgered dev divergences,
held-out outcome hash matches (0 held-out divergences),
0 un-ledgered. Existing 91-case parity: 81 score/tier + 10
ranking, 0 failures. gemqini is excluded by W-3 (above),
not ledgered.

## Escalation / deviations

- E6 trigger 7.2.1 (xyz) RESOLVED by replacement + widened
  hygiene; mechanism verified PACKAGE_SEQUENCE (above).
- `win-02-feni` KNOWN_FAIL ratified by E6 (FairEmail
  outranks Gemini in core-124); measured breakdown above,
  escape-hatch flag for P5b-W1 noted.
- acc-08 `agv` mustRankAbove (not mustNotAppear) stands as
  measured baseline behavior (E6 3e conditional accept;
  acceptance-five untouched by F1).
- C3 denominator preservation via Scam Shield on camz
  (item 3) is an F1 executor choice to keep the spec
  >= 48 bound after the mandated W-5 removal; it adds a
  violation to an already-KNOWN_FAIL trap, no desired
  weakening anywhere.
- Deferred non-blocking review findings (documented, not
  fixed in F1): replica prior math is order-checked not
  value-checked (#3); C3 denominator padding beyond the
  meaningful traps (#5); C1 easy-nonsense skew, lean on
  C1+C2 (#6); replay bar/churn is a model baseline, label
  as such in P5b (#7); latency P5b ceiling is procedural,
  Gate guard is 15000 us (#8); held-out hash covers failing
  ids only, desired-weakening protection remains
  review-only per spec 4.3.1 (#2 remainder);
  `--update-ledger` rewrites baseline formatting (#1
  remainder).

## P5b unlock checklist (numeric, from measured F1 baseline)

- **Add5 (first)**, E6 section 5.2 thresholds:
  fen family 5/5 flip PASS (win-01 topK=2 + Gemini above
  Bitwarden/Files; win-01b top1; win-02-feni top1 subject
  to the 69-point escape-hatch flag above; win-03/04 top1);
  B-dev curated window top1 >= 0.80 (baseline 5/24 =
  0.2083, win-01 topK gated separately);
  heldOutWindowTop1 >= 0.75 over 212 (baseline 0.3679,
  +/-4.9% CI at 200 H-heldout) AND dev-minus-held-out
  gap <= 0.12 (baseline -0.0465);
  C1 rejection >= 99.5% AND clean >= 23/24 AND
  **FP_C1 <= baseline_FP_C1 = 0**;
  C1+C2 rejection >= 98.0% AND
  **FP_C1C2 <= baseline 41 + 15 = 56** (delta +15 binding,
  supersedes +22) + 0 window delta on plok/olp/xsw/cde;
  C3 hard 0 violations across all 16 traps (baseline
  6/48 on camz/plok);
  jsParityDivergenceLedger stays empty + 91-case parity
  green; acceptance 8/8, capViolations 0;
  latency median <= 2.0 x 390 = 780 us.
- **Add6**: flip 14 alias KNOWN_FAILs; alias-02-ail and
  alias-13-ao stay PASS; literals strictly above Tier 2.5.
  **B3 wiring (mandatory)**: adapter must consume
  `catalogAliases` and enforce `expectedCatalogTierLabel`
  (tier placement asserted in harness, not just
  literals-above/catalog-in-topK); remove
  `acknowledgedInertInputs` entries and re-baseline in the
  same PR. Until then alias tier placement is ungated.
- **Add4**: flip rep-01..04; rep-05 avgSlotChurn
  <= 0.06 + 0.05; tail-slot only, capViolations 0.
  **B3 wiring**: adapter consumes `newInstallPrior`;
  cap-07/09/10 acknowledgments for it removed +
  re-baseline in the same PR.
- **Add3**: flip rep-06..08; rep-09/rep-10 stay PASS;
  capViolations 0; manifest stays 21.
  **B3 wiring**: adapter consumes `graphPrior`;
  cap-07/09/10 acknowledgments for it removed +
  re-baseline in the same PR.
- **queryLearningPrior**: no Add owns it yet; whichever P5b
  unit introduces query learning must wire it through the
  adapter, remove cap-09/10 acknowledgments, and
  re-baseline. Cap 10/10 must not be cited as unified-cap
  evidence until graph+newInstall+queryLearning+catalog
  inputs all actually run through the adapter and the cap
  cases are re-baselined with zero acknowledgments left.
- **Add2b**: rep-05 avg <= 0.20, peak <= 0.40, anchor
  <= 0.10 under combined priors.
- Every P5b PR: explicit knownFailLedger + baseline diff,
  no weakening of `desired`, held-out summary updated only
  at gate time via writeSnapshot, held-out JS parity by
  outcome hash only.
