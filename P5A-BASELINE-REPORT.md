# P5A-BASELINE-REPORT.md — measured baseline (300-case expansion)

## Provenance

- Branch `feat/p5a-corpus-harness`, rebased onto `main` `9eab6bc`
  (0.108.0). Scorer files (`DikcizFuzzySearch.kt`,
  `DikcizFrecency.kt`, `frecency-apps/script.js`, parity corpus)
  are byte-identical between `53e6ac5` (0.107.0) and `9eab6bc`
  (verified `git diff --stat` empty), so this is the shipped
  0.107.0/0.108.0 scorer truth.
- Baseline snapshot measured at commit `273140c`
  (`recordedAtCommit` in `search-eval-baseline-v1.json`) on
  juju-wsl, JDK Temurin 17.0.21.1+2 (`~/dikciz-build/jdk-17`),
  Android SDK `~/dikciz-build/android-sdk`, Node v24.21.0
  (juju) / v24.22.1 (VM). Tracked-tree tarball transfer under
  owner standing approval verbatim: "Standing approval: for
  deepyeet/dikciz-launcher and my other own repos, build/test/sign
  transferred trees on juju-wsl despite the execution-risk check,
  autonomously, until I revoke it". No merge/push/sign/install.
- Protocol (spec 3.2, exact order): hygiene suite first
  (13/13 hygiene+metrics+replay tests green), then
  `DikcizSearchEvalGateTest -Ddikciz.eval.writeSnapshot=true`
  measured all 300 cases (BUILD SUCCESSFUL, curated ledger
  mismatches 0), triage below, baseline locked, locked-mode
  gate re-run (see P5A-GATE.md expansion section for counts).
- Zero production scorer/UI/manifest behavior change. Sole
  non-test/resource/script touch: `app/build.gradle.kts`
  forwards `dikciz.eval.*` system properties to the test JVM
  (same pattern as existing docsDiscovery forwarding; test
  infrastructure only). The permitted ≤15-line delegator was
  NOT needed and NOT added: `explainSearchMatching` dereferences
  stubbed Android `ComponentName` on the JVM classpath, so the
  harness ranks via production `rankSearchMatchingBy` +
  `explainApp`, recomputes prior components from the documented
  formula with production constants, and cross-checks replica
  order == production order on every case.

## Corpus composition (300 = 208 dev / 92 held-out)

| Cat | Dev | Held-out | Pool |
|---|---:|---:|---|
| A acceptance | 8 | 0 | core-124 |
| B window typos | 24 | 12 | core-124 |
| C garbage C1/C2/C3 | 24/20/16 | 0 | core-512 |
| D alias Tier 2.5 | 16 | 0 | core-124 |
| E new-install/churn replay | 5 | 0 | replay subset |
| F app-graph replay | 5 | 0 | replay subset |
| G cap invariants | 10 | 0 | core-124 |
| H synthetic typos | 80 (seed 71001) | 80 (seed 72002) | core-124 |
| **Total** | **208** | **92** | |

core-512 = core-124 + 388 seeded synthetic apps (seed 51201).
Cat H dev/held-out target partitions are disjoint (even/odd
sorted eligible index); collision hygiene verified in
`DikcizSearchEvalCorpusHygieneTest`. Held-out baseline is locked
by `{expectedFailCount: 65, ledgerSha256:
5fa547d257d513e686bb923f3bdb173c36635314fd3049bf15060a26cfa5f934}`
— no held-out ids/queries in the baseline file.

## Measured summary (shipped scorer, zero predicted numbers)

| total | dev | held-out | desired PASS | KNOWN_FAIL |
|---:|---:|---:|---:|---:|
| 300 | 208 | 92 | 140 | 160 |

KNOWN_FAIL by targetAdd: P5b-Add5 139, P5b-Add6 14,
P5b-Add4 4, P5b-Add3 3. (Dev failing 95, held-out failing 65.)

- top1Overall 0.3952; by category: acceptance 1.000 (8/8),
  B-dev 0.2083 (5/24), B-heldout 0.1667 (2/12), H-dev 0.4625
  (37/80), H-heldout 0.3125 (25/80), cap-invariant 1.000 (6/6
  top1 cases; all 10 cap cases pass).
- devWindowTop1 0.4038 (42/104), heldOutWindowTop1 0.2935
  (27/92), devMinusHeldOutGap 0.1104.
- MRR 0.3784, Recall@5 0.4045 (220 targeted cases).
- capViolations 0 across all 300 cases.
- Latency core-512 (14 queries, 200 warmup / 100 measured
  iterations, per-query): median 396 us, p95 466 us.

### Stratified garbage (core-512)

| Bucket | Clean cases | FP pairs | Denominator | Pair rejection |
|---|---:|---:|---:|---:|
| C1 pure nonsense | 23/24 | 2 | 12,288 | 0.9998 |
| C2 keyboard walk | 12/20 | 41 | 10,240 | 0.9960 |
| C1+C2 | — | 43 | 22,528 | 0.9981 |
| C3 explicit traps | 13/16 | 6 violations | 48 forbidden pairs | — |

C2 FP concentration: plok 9, mnbv 9, qwer 8, oiu 5, plm 4,
ujik 3, xsw 2, okm 1. C3 baseline violations (KNOWN_FAIL traps,
targetAdd P5b-Add5): garb-c3-05-camz (Camera/Camcorder/Cam
present), garb-c3-10-fen (Files present via package
subsequence `org.fossify.filemanager`), garb-c3-13-plok
(Pushover + Pocket Casts present).

### Replay baseline (E/F implemented, pure JVM)

- rep-01..04 (Add4): KNOWN_FAIL as designed (baseline ignores
  installedAtMin; rep-04 `ot` tie 33/33 broken by label to
  Notes over Notion).
- rep-05 steady churn: PASS, avgSlotChurn 0.06,
  peakSlotChurn 0.20, top1AnchorChurn 0.0, 21 snapshots.
  Frecency half-life read from production:
  `DikcizFrecencyConfiguration.DEFAULT_HALF_LIFE_DAYS = 7.0`
  (10080 minutes).
- rep-06..08 (Add3): KNOWN_FAIL as designed (baseline ignores
  transitions; margins inside the 12 cap: rep-06 KeePassDX 92
  vs 1Password 91 effective, rep-08 Notion text 53 vs Spotify
  52 on `oti`).
- rep-09 no-bleed, rep-10 cold-start: PASS (BLOCKING_NOW).

## JS parity divergence ledger (exactly 1)

`scripts/check-eval-js-parity.mjs`: 104 jsParityRequired cases
(Cats A+B+C dev+held-out), 1 ledgered divergence, 0 held-out,
0 un-ledgered. Existing 91-case parity: 81 score/tier + 10
ranking, 0 failures.

| id | Kotlin | JS | Fix unit |
|---|---|---|---|
| win-23-gemqini | top1 Gemini (`com.google.android.apps.bard`), target matched | no match | P5b-Add5 |

Kotlin is correct (spec section 2); P5b-Add5 merge gate
requires `jsParityDivergenceLedger` empty.

## Escalation (spec 7.2)

- **Trigger 1 HIT, adjudication owed**: C1 query `xyz` matches
  real core-124 apps at baseline (mpv, Bluesky via edit path;
  FP_C1 = 2, the only C1 failures). Per spec this stops for E6
  to decide reclassify-to-C2 vs track-as-baseline-bug. Executor
  chose the conservative non-weakening option to complete the
  instrument: `xyz` stays in C1, desired unchanged
  (maxAllowedMatches 0), baseline KNOWN_FAIL targetAdd
  P5b-Add5, reason field flags the escalation. E6 adjudication
  required before merge; reclassification is a corpus minor
  version bump if directed.
- Trigger 2 not hit: C1+C2 rejection 0.9981 >= 0.985.
- Trigger 3 not hit: 1 total JS divergence (gemqini only).
- Trigger 4 not hit: no production delegator needed.
- Trigger 5 not hit: latency median 396 us < 5000 us.
- Trigger 6 not hit: acceptance 8/8, cap 10/10 PASS.

## Triage / deviations from spec text (honest list)

1. Rebased onto main `9eab6bc` (0.108.0) per task; scorer
   identical to `53e6ac5` (above).
2. `win-02-feni` is KNOWN_FAIL in core-124 (FairEmail literal
   subsequence outranks Gemini), contradicting spec 3.1 "lock
   feni PASS" which was measured on the v1 36-app pool without
   FairEmail. Measured truth in the expanded pool wins; E6 to
   adjudicate. B-dev PASS set: apoy, apoyify, wjayapp, gemqini,
   gemmini.
3. C1: `mnbv` reclassified to C2 (bottom-row keyboard walk,
   9 synthetic FPs), `zzz` replaced by `zzzz` (Zephyr Quartz
   FP); `xyz` kept + escalated (above). C2 walks that are
   literal subsequences of many labels (ert/wer/tyui/asdf/qaz/
   qwert/vbnm/sdfg/cvbn/iop) rejected as cde/olp-class
   classification errors and replaced with verified walks.
4. Cat D additions to reach 16: ao guard, pw, vpm, text msg.
   Spec also named vault/gmil; omitted to hit the 16/300 count
   (pw covers password-manager, vpm covers typo'd alias).
5. acc-08 `agv`: Voice present below AdGuard VPN via package
   subsequence, so desired is mustRankAbove (Carbon wording
   "absent or strictly below"), not mustNotAppear.
6. Replay sketches corrected where impossible under the tier/
   cap contract: rep-06 competitor KeePassDX (PassAndroid is
   Tier-1 prefix on `pass`, graph prior cannot beat Tier 1);
   rep-08 query `oti` vs Notion (Carbon `pot` text gap 13 >
   cap 12 could never flip).
7. Old v1 corpus/harness test deleted in E4 (not E1) so every
   commit stays green; E4 split into code + measurement commits.
8. Baseline JSON carries one extra field,
   `jsParityKotlinOutcomes` (104 entries), the Kotlin authority
   the JS script compares against; ledger JS side is filled by
   `check-eval-js-parity.mjs --update-ledger`, locked mode
   verifies exact equality.
9. Latency reported per-query (iteration = 14 queries ranked
   over core-512; median/p95 of iteration time / 14).

## P5b unlock checklist (numeric, from measured baseline)

- Add5 (first): heldOutWindowTop1 >= 0.75 (baseline 0.2935)
  AND dev-minus-held-out gap <= 0.12 (baseline 0.1104);
  C1 rejection >= 99.5% AND clean >= 23/24 AND FP_C1 <= 2;
  C1+C2 rejection >= 98.0% AND FP_C1C2 <= 43 + 22 = 65;
  C3 zero violations on BLOCKING_NOW traps and flip the 3
  KNOWN_FAIL traps (camz/fen/plok); jsParityDivergenceLedger
  empty (gemqini JS port + parity cases); acceptance 8/8,
  capViolations 0, 91-case parity green; latency median
  <= 2.0 x 396 = 792 us.
- Add6: flip 14 alias KNOWN_FAILs; alias-02-ail and
  alias-13-ao stay PASS; literals strictly above Tier 2.5.
- Add4: flip rep-01..04; rep-05 avgSlotChurn <= 0.06 + 0.05;
  tail-slot only, capViolations 0.
- Add3: flip rep-06..08; rep-09/rep-10 stay PASS;
  capViolations 0; manifest stays 21.
- Add2b: rep-05 avg <= 0.20, peak <= 0.40, anchor <= 0.10
  under combined priors.
- Every P5b PR: explicit knownFailLedger + baseline diff,
  no weakening of `desired`, held-out summary updated only at
  gate time via writeSnapshot.
