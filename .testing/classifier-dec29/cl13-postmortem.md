# CL-13 sealed gate postmortem (dec29 classifier v2)

One-shot locked v4a evaluation run 2026-12-30 against
the CL-11 candidate. `shipNewModel: false`. The
candidate model and popular table are NOT shipped;
assets and provenance revert to the base
(0ebf6962) versions in this commit. No tuning on the
locked set was done or will be done from this record.
Locked attempts used: 1 of 2.

## What improved

Candidate vs base on sealed 610 (masked phone regime):

- coverage 26.9% (164) vs 24.8% (151)
- bucket precision 89.0% (Wilson 83.3-92.9) vs 74.8%
- leaf precision 84.1% (77.8-89.0) vs 65.6%
- wrongly shown as Finance 0 vs 1; encryption-to-
  Finance 0; icon-only triggers 0 (icon weights zero)
- phone tail final 26.0% cov / 82.1% bucket vs base
  18.0% / 55.6%; phone unmasked final 68.3% / 97.1%
  vs 64.9% / 94.5%; popular tier 400/400 correct
- v3 bucket 84.5% vs 81.3%, leaf 81.6% vs 66.4%
- v2 bucket/leaf 100% on covered rows

## Gates failed (15 of 33)

- G-1 masked v4a acceptable Wilson 83.3 < 88, strict
  83.3 < 85; phone tail acceptable/strict Wilson
  below 88/85 (tail final bucket 82.1% point)
- G-2a acceptable Wilson 83.3 < 85
- G-2b LifeContext Wilson 83.3 < 88, ActivityMode
  84.7 < 88
- G-3 paired coverage delta lower -1.3pp < +10pp;
  tail coverage 26.0% (Wilson < 55); unmasked auto
  57.1% < 60; unmasked total 68.3% < 78
- G-4 Finance coverage 6/50=12% vs base 16/50=32%
- G-6 locked ECE 0.0927 > 0.08 (Dev-CV OOF 0.0733);
  tier monotonicity: T6 centroid 100% (n=9) above
  T4 83.0% / T5 72.7% beyond 2pp tolerance
- G-7 v2 coverage 27 <= 57; v3 coverage 103 <= 106

Gates passed include G-2a bucket Wilson/precision,
G-2b leaf, G-2c model tier + developer/centroid
non-inferiority, G-4 no-zero-bucket and worst-bucket
78.9% >= 75, all G-5, G-6 Dev-CV ECE, G-7 v2/v3
bucket precision, G-1 phone unmasked auto precision.

## Root causes

1. The pre-registered Dev-CV objective (bucket
   precision >= 0.88, leaf >= 0.76, ECE <= 0.08)
   selected a precision-first operating point
   (margin 1.7, pMin 0.5, tau 1.0). Coverage gates
   (+10pp paired, tail 55%, total 78%) are not
   reachable at that precision with this feature
   set: Dev-CV OOF coverage was 21.4%.
2. Scarce domains starve: locked Shopping 1/50,
   Social 2/50, Food 2/21, Communication 5/31
   covered. Dev-CV scarce domains (office 8,
   payments 10, groceries 12, food 14 rows) cannot
   support their leaves; augmentation alpha>0
   raised precision but cut coverage and ECE, so
   EXP-16 correctly chose alpha=0.
3. Pruning cliff: in-loop family-cap pruning is
   required to fit 128 KB and costs coverage
   (EXP-0 32.1% cov at 80.0% precision unpruned vs
   EXP-7 20.2% at 88.3% pruned).
4. Popular pool ceiling: verified-certainty pool
   measured ~2.5k, not ~3,250; candidate popular
   2,397 packages left phone auto coverage at
   400/700 = 57.1%, same hits as base.
5. Finance coverage fell because precision-first
   abstention hits scarce Finance leaves hardest,
   even though wrong-Finance went to zero.

## What would have to change (v5 contingency)

Per plan: at most one retry, tightened 97.5% CI,
fresh sealed set, only after this postmortem.
Evidence-backed directions, Dev-CV only:

- Re-register the objective before any v5 run:
  either coverage gates come down to what a
  precision-first model can reach, or the objective
  trades precision (e.g. bucket >= 0.85) for
  coverage explicitly. Do not keep both.
- More lawful labelled data for scarce domains
  (Shopping/Social/Food/Communication/Finance
  leaves) is the binding constraint, not epochs,
  L2, balance or augmentation as tested.
- Popular coverage needs a larger verified pool or
  a recorded certainty relaxation; 57.1% auto
  coverage cannot pass a 60% gate by selection
  tweaks alone.

## Kept regardless

Ablations EXP-0..16, augmentation-v2 (unused at
alpha=0), tokenizer mainActivity fix, hierarchical
pooling code, zero-transit diagnostics aggregate,
phone-set eval, full gate evaluator, this record.
Shipped model remains base 55a4f06e...; candidate
c1668ec8... is recorded here and in the eval JSON,
not in the asset tree.
