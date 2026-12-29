#!/usr/bin/env python3
"""One-time D29-15 locked evaluation: base vs new model.

Reads category-test-v3.json exactly once for the ship
decision and writes category-locked-eval-v3.json with
raw counts. Refuses to run again once that record
exists: a second run after changing the model needs a
new test set. Popular lookup is masked for both arms;
D29-2 guards apply to both.
"""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from train_category_classifier import (  # noqa: E402
    REGIME_ABLATE, ROOT, guarded_metrics, guarded_predict,
    quantised_model,
)

LOCKED = (ROOT / "app/src/testDikcizDebug/resources"
          / "category-test-v3.json")
OUT = (ROOT / "app/src/testDikcizDebug/resources"
       / "category-locked-eval-v3.json")
NEW_MODEL = (ROOT / "app/src/dikciz/assets/categories"
             / "classifier-model-v1.json")
OLD = (ROOT / "app/src/testDikcizDebug/resources"
       / "category-eval-v2.json")
PGP = (ROOT / "app/src/testDikcizDebug/resources"
       / "category-pgp-regression-v1.json")


def load_model(path):
    asset = json.loads(pathlib.Path(path).read_text())
    return quantised_model(asset), asset["marginThreshold"]


def main():
    if len(sys.argv) != 2:
        print("usage: evaluate_locked_test.py <base-model.json>",
              file=sys.stderr)
        return 2
    if OUT.exists():
        print("locked evaluation already recorded; a second "
              "run needs a new test set", file=sys.stderr)
        return 1
    locked = json.loads(LOCKED.read_text())
    rows = locked["rows"]
    base, base_margin = load_model(sys.argv[1])
    new, new_margin = load_model(NEW_MODEL)
    arms = {}
    for name, model, margin in (
            ("base", base, base_margin),
            ("new", new, new_margin)):
        arms[name] = {
            regime: guarded_metrics(model, rows, margin, regime)
            for regime in REGIME_ABLATE
        }
    old_rows = json.loads(OLD.read_text())["heldOut"]
    old = {}
    for name, model, margin in (
            ("base", base, base_margin),
            ("new", new, new_margin)):
        old[name] = {
            regime: guarded_metrics(model, old_rows, margin, regime)
            for regime in REGIME_ABLATE
        }
    pgp_rows = [{
        "packageName": app["packageName"],
        "name": app["label"],
        "domain": "password_auth",
        "permissions": [],
        "descriptionTokens": [],
    } for app in json.loads(PGP.read_text())["apps"]]
    pgp = {}
    for name, model, margin in (
            ("base", base, base_margin),
            ("new", new, new_margin)):
        pgp[name] = [
            guarded_predict(
                model, row, margin, "packageLabelPermissions")
            for row in pgp_rows
        ]
    primary_base = arms["base"]["packageLabelPermissions"]
    primary_new = arms["new"]["packageLabelPermissions"]
    gate = {
        "coverageHigher":
            primary_new["coverage"] > primary_base["coverage"],
        "bucketPrecisionNotLower":
            primary_new["bucketPrecision"]
            >= primary_base["bucketPrecision"],
        "bucketWilsonLowerAtLeast085":
            primary_new["bucketWilson95"][0] >= 0.85,
        "wrongFinanceNotMore":
            primary_new["wronglyShownAsFinance"]
            <= primary_base["wronglyShownAsFinance"],
        "pgpNoNewWrongBucket": all(
            new_pred == "password_auth"
            or new_pred == base_pred
            for base_pred, new_pred in zip(pgp["base"], pgp["new"])),
        "old254BucketNotBelowBase":
            old["new"]["packageLabelPermissions"]["bucketPrecision"]
            >= old["base"]["packageLabelPermissions"]["bucketPrecision"],
    }
    gate["shipNewModel"] = all(gate.values())
    record = {
        "version": 3,
        "note": (
            "One-time locked evaluation (D29-15). Popular "
            "masked, D29-2 guards on both arms. Per-bucket "
            "Wilson intervals are wide at these counts; "
            "read counts, not just rates."
        ),
        "lockedRows": len(rows),
        "lockedRowsSha256": locked["rowsSha256"],
        "baseMarginThreshold": base_margin,
        "newMarginThreshold": new_margin,
        "arms": arms,
        "old254Regression": old,
        "pgpFixturePredictions": pgp,
        "shipGate": gate,
    }
    OUT.write_bytes(json.dumps(
        record, indent=1, sort_keys=True).encode() + b"\n")
    print(json.dumps({
        "base": primary_base, "new": primary_new,
        "gate": gate,
    }, indent=1, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
