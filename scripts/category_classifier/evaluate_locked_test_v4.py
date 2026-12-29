#!/usr/bin/env python3
"""One-shot sealed v4a evaluation (CL-4, gates for CL-13).

Verifies the sealed file against the in-repo SHA-256
commitment, refuses to run if an evaluation record
already exists (Bonferroni attempt cap: v4a at 95% CI,
at most one pre-registered v5 retry at 97.5% CI after a
written postmortem), scores base vs candidate with
popular masked, and writes the gate record. Phone-set
views are Python approximations (popular lookup +
masked model); tier monotonicity G-6 and on-device
tiers are Kotlin-side checks in CL-12/CL-13 and are
recorded here as not evaluated, never as passed.
"""
import argparse
import collections
import hashlib
import json
import math
import pathlib
import random
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from train_category_classifier import (  # noqa: E402
    DOMAINS, PURPOSE_PROJECTION, guarded_predict,
    quantised_model, row_features,
)

REGIME = "packageLabelPermissions"


def wilson_z(correct, covered, z):
    if not covered:
        return [0.0, 0.0]
    phat = correct / covered
    denom = 1 + z * z / covered
    centre = (phat + z * z / (2 * covered)) / denom
    half = z * math.sqrt(
        phat * (1 - phat) / covered
        + z * z / (4 * covered * covered)) / denom
    return [round(max(0.0, centre - half), 4),
            round(min(1.0, centre + half), 4)]


def load_model(path):
    asset = json.loads(pathlib.Path(path).read_text(
        encoding="utf-8"))
    return quantised_model(asset), asset["marginThreshold"]


def predict_all(model, margin, rows):
    return [guarded_predict(model, row, margin, REGIME)
            for row in rows]


def summarise(rows, predictions, z):
    covered = leaf = bucket = acceptable = wrong_finance = 0
    confusion = collections.Counter()
    for row, predicted in zip(rows, predictions):
        if predicted is None:
            continue
        covered += 1
        leaf += predicted == row["domain"]
        bucket += (PURPOSE_PROJECTION[predicted]
                   == PURPOSE_PROJECTION[row["domain"]])
        acceptable += (
            predicted == row["domain"]
            or predicted in row.get("acceptableDomains", [])
            or PURPOSE_PROJECTION[predicted]
            == PURPOSE_PROJECTION[row["domain"]])
        wrong_finance += (
            PURPOSE_PROJECTION[predicted] == "Finance"
            and PURPOSE_PROJECTION[row["domain"]] != "Finance")
        confusion[(row["bucket"],
                   PURPOSE_PROJECTION[predicted])] += 1
    return {
        "n": len(rows), "covered": covered,
        "coverage": round(covered / len(rows), 4) if rows else 0,
        "leafCorrect": leaf,
        "leafPrecision": round(leaf / covered, 4) if covered else 0,
        "leafWilson": wilson_z(leaf, covered, z),
        "bucketCorrect": bucket,
        "bucketPrecision": (
            round(bucket / covered, 4) if covered else 0),
        "bucketWilson": wilson_z(bucket, covered, z),
        "acceptableCorrect": acceptable,
        "acceptablePrecision": (
            round(acceptable / covered, 4) if covered else 0),
        "acceptableWilson": wilson_z(acceptable, covered, z),
        "wronglyShownAsFinance": wrong_finance,
        "bucketConfusion": {
            f"{a} -> {b}": count
            for (a, b), count in sorted(confusion.items())
            if a != b},
    }


def paired_coverage_bootstrap(rows, base_pred, cand_pred, z):
    """Developer-cluster bootstrap of coverage delta."""
    clusters = collections.defaultdict(list)
    for index, row in enumerate(rows):
        clusters[row.get("developerGroup",
                         row["packageName"])].append(index)
    keys = sorted(clusters)
    rng = random.Random(20261229)
    deltas = []
    for _ in range(10000):
        base_cov = cand_cov = total = 0
        for _ in keys:
            for index in clusters[rng.choice(keys)]:
                total += 1
                base_cov += base_pred[index] is not None
                cand_cov += cand_pred[index] is not None
        deltas.append((cand_cov - base_cov) / total)
    deltas.sort()
    alpha = 0.05 if z < 2.0 else 0.025
    lower = deltas[int(alpha * len(deltas))]
    return {"deltaCoverageLower": round(lower, 4),
            "iterations": len(deltas)}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--locked-path", required=True)
    parser.add_argument(
        "--commitment",
        default=str(ROOT / "scripts/category_classifier"
                    / "locked-v4-commitment.json"))
    parser.add_argument("--base-model", required=True)
    parser.add_argument(
        "--candidate-model",
        default=str(ROOT / "app/src/dikciz/assets/categories"
                    / "classifier-model-v1.json"))
    parser.add_argument(
        "--out",
        default=str(ROOT / "app/src/testDikcizDebug/resources"
                    / "category-locked-eval-v4.json"))
    parser.add_argument("--ci-z", type=float, default=1.96)
    args = parser.parse_args(argv)
    out = pathlib.Path(args.out)
    if out.exists():
        print("locked v4 evaluation already recorded; a "
              "second run needs the pre-registered v5 "
              "contingency with postmortem", file=sys.stderr)
        return 1
    sealed_text = pathlib.Path(args.locked_path).read_text(
        encoding="utf-8")
    commitment = json.loads(pathlib.Path(
        args.commitment).read_text(encoding="utf-8"))
    file_sha = hashlib.sha256(
        sealed_text.encode("utf-8")).hexdigest()
    if file_sha != commitment["sealedFileSha256"]:
        print("sealed file SHA-256 does not match commitment",
              file=sys.stderr)
        return 1
    sealed = json.loads(sealed_text)
    rows = sealed["rows"]
    canonical = json.dumps(
        rows, sort_keys=True, separators=(",", ":"),
        ensure_ascii=False).encode("utf-8")
    if hashlib.sha256(canonical).hexdigest() != \
            commitment["sealedRowsSha256"]:
        print("sealed rows SHA-256 does not match commitment",
              file=sys.stderr)
        return 1
    if len(rows) != commitment["nRows"]:
        print("sealed row count does not match commitment",
              file=sys.stderr)
        return 1
    base, base_margin = load_model(args.base_model)
    cand, cand_margin = load_model(args.candidate_model)
    base_pred = predict_all(base, base_margin, rows)
    cand_pred = predict_all(cand, cand_margin, rows)
    z = args.ci_z
    arms = {
        "base": summarise(rows, base_pred, z),
        "candidate": summarise(rows, cand_pred, z),
    }
    consensus_rows = [row for row in rows
                      if row["labelTier"] != "a-only"]
    consensus_pred = [pred for row, pred in zip(rows, cand_pred)
                      if row["labelTier"] != "a-only"]
    arms["candidateConsensusSubset"] = summarise(
        consensus_rows, consensus_pred, z)
    per_bucket = {}
    for bucket in sorted({row["bucket"] for row in rows}):
        part = [(row, pred) for row, pred in zip(rows, cand_pred)
                if row["bucket"] == bucket]
        per_bucket[bucket] = summarise(
            [row for row, _ in part], [pred for _, pred in part], z)
    finance_base = summarise(
        [r for r in rows if r["bucket"] == "Finance"],
        [p for r, p in zip(rows, base_pred)
         if r["bucket"] == "Finance"], z)
    finance_cand = per_bucket.get("Finance", {})
    bootstrap = paired_coverage_bootstrap(
        rows, base_pred, cand_pred, z)
    cand_summary = arms["candidate"]
    base_summary = arms["base"]
    gates = {
        "G-2a-acceptableWilson>=0.85":
            cand_summary["acceptableWilson"][0] >= 0.85,
        "G-2a-bucketWilson>=0.82":
            cand_summary["bucketWilson"][0] >= 0.82,
        "G-2a-bucketPrecision>=base":
            cand_summary["bucketPrecision"]
            >= base_summary["bucketPrecision"],
        "G-2b-leafWilson>=0.72":
            cand_summary["leafWilson"][0] >= 0.72,
        "G-2b-leafPrecision>=base":
            cand_summary["leafPrecision"]
            >= base_summary["leafPrecision"],
        "G-3-pairedCoverageDeltaLower>=0.10":
            bootstrap["deltaCoverageLower"] >= 0.10,
        "G-4-financeCoverage>base":
            finance_cand.get("coverage", 0)
            > finance_base["coverage"],
        "G-4-noBucketZeroCovered": all(
            part["covered"] > 0 for part in per_bucket.values()),
        "G-5-wrongFinance<=base":
            cand_summary["wronglyShownAsFinance"]
            <= base_summary["wronglyShownAsFinance"],
        "G-1-phoneAutoTier": "not-evaluated-python",
        "G-2c-suggestTier": "not-evaluated-python",
        "G-6-monotonicityEce": "not-evaluated-python",
        "G-7-historicalNonRegression": "not-evaluated-python",
    }
    evaluated = [value for value in gates.values()
                 if isinstance(value, bool)]
    record = {
        "version": 4, "ciZ": z, "regime": REGIME,
        "lockedRows": len(rows),
        "sealedRowsSha256": commitment["sealedRowsSha256"],
        "arms": arms, "perBucketCandidate": per_bucket,
        "pairedCoverageBootstrap": bootstrap,
        "gates": gates,
        "shipNewModel": bool(evaluated) and all(evaluated)
        and len(evaluated) == len(gates),
        "note": "shipNewModel requires every gate including "
                "Kotlin-side G-1/G-2c/G-6/G-7; Python-only "
                "run can never ship by itself.",
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(record, indent=1, sort_keys=True)
                   + "\n", encoding="utf-8")
    print(json.dumps({"base": base_summary,
                      "candidate": cand_summary,
                      "gates": gates}, indent=1, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
