#!/usr/bin/env python3
"""200-app Py<->Kt hierarchical logit parity fixture.

Scores the first 200 Dev-CV rows (package+label+
permissions regime) with the shipped model weights and
tau=1.0 bucket pooling; Kotlin must reproduce winner,
delta_bucket and top-bucket probability within 1e-9.
"""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from train_category_classifier import (  # noqa: E402
    MODEL_PATH, hierarchical_scores, quantised_model,
    row_features,
)

ROOT = pathlib.Path(__file__).resolve().parents[2]
FIXTURE = (
    ROOT / "app/src/testDikcizDebug/resources"
    / "hierarchical-parity-v1.json"
)
TAU = 1.0
MARGIN = 1.0


def build():
    model = quantised_model(json.loads(
        MODEL_PATH.read_text(encoding="utf-8")))
    rows = json.loads((
        ROOT / "app/src/testDikcizDebug/resources"
        / "category-dev-cv-v1.json").read_text(
            encoding="utf-8"))["rows"][:200]
    cases = []
    for row in rows:
        features = row_features(row, ("desc",))
        scores = model.scores(features)
        winner, delta, top_prob = hierarchical_scores(scores, TAU)
        text_features = [
            f for f in features if not f.startswith("perm:")]
        text_known = any(f in model.index for f in text_features)
        cases.append({
            "packageName": row["packageName"],
            "name": row["name"],
            "permissions": row["permissions"],
            "winner": winner,
            "delta": delta,
            "topBucketProb": top_prob,
            "textMatched": text_known,
        })
    return {"version": 1, "tau": TAU, "margin": MARGIN,
            "cases": cases}


if __name__ == "__main__":
    data = build()
    FIXTURE.write_text(
        json.dumps(data, ensure_ascii=False, indent=1,
                   sort_keys=True) + "\n",
        encoding="utf-8")
    print(f"wrote {FIXTURE} ({len(data['cases'])} cases)")
