#!/usr/bin/env python3
"""CL-8 ablation runner infrastructure (CL-9 executes).

Every experiment changes exactly one variable from its
parent config and runs on 5-fold Dev-CV only. The runner
refuses locked paths, refuses multi-variable diffs, and
records coverage / bucket precision / Wilson lower bound
/ leaf precision / finance coverage / wrong-Finance /
pruned bytes per run.
"""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from train_category_classifier import (  # noqa: E402
    DEFAULT_CV_CONFIG, run_dev_cv,
)

ROOT = pathlib.Path(__file__).resolve().parents[2]
DEV_CV = (
    ROOT / "app/src/testDikcizDebug/resources"
    / "category-dev-cv-v1.json"
)

# EXP-0: DW-6 base hyperparameters on unified Dev-CV,
# post-hoc pruning (EXP-6 toggles in-loop pruning).
# The executed CL-9/CL-10 suite lives in
# run_ablations.py (parallel, OOF score reuse); this
# module keeps the registry and single-run entry point.
BASE_CONFIG = {**DEFAULT_CV_CONFIG, "prune_in_loop": False}

# id -> (parent, variable, candidate values)
EXPERIMENTS = {
    "EXP-0": (None, None, [None]),
    "EXP-1": ("EXP-0", "epochs", [40, 80, 120]),
    "EXP-2": ("EXP-0", "l2", [0.0003, 0.001, 0.003, 0.01]),
    "EXP-3": ("EXP-2", "margin",
              [round(0.4 + 0.1 * i, 2) for i in range(29)]),
    "EXP-4": ("EXP-0", "desc_dropout", [0.35, 0.50, 0.65, 0.85]),
    # EXP-5 (display names) and EXP-8/9/10 (corpus caps,
    # Wallet split, balance weights) change the corpus,
    # not a config scalar; CL-9 supplies corpus variants
    # through run_experiment(rows=...) with variable
    # recorded as "corpus".
    "EXP-5": ("EXP-0", "corpus", ["display-names"]),
    "EXP-6": ("EXP-0", "prune_in_loop", [True, False]),
    "EXP-7": ("EXP-6", "family_caps", [True]),
    "EXP-8": ("EXP-0", "corpus", ["fdroid-cap-24", "fdroid-cap-36"]),
    "EXP-9": ("EXP-8", "corpus", ["wallet-security-split"]),
    "EXP-10": ("EXP-9", "corpus", ["inverse-sqrt-balance"]),
    "EXP-11": ("B1", "tau", [0.6, 0.8, 1.0, 1.25]),
    "EXP-12": ("PREV", "ablate", [(), ("pkg_sub",)]),
    "EXP-13": ("PREV", "ablate", [(), ("unicode",)]),
    "EXP-14": ("PREV", "ablate", [(), ("main_act",)]),
    "EXP-15": ("PREV", "icon_cap", [0.12, 0.0]),
    "EXP-16": ("PREV", "augmentation_alpha",
               [0.0, 0.05, 0.10, 0.20, 0.30]),
}


def load_dev_cv(path=DEV_CV):
    if "locked" in str(path) or "test-v4" in str(path) \
            or "test-v3" in str(path):
        raise ValueError(f"refusing locked path {path}")
    return json.loads(pathlib.Path(path).read_text(
        encoding="utf-8"))["rows"]


def single_variable_diff(parent, child):
    """Keys whose values differ; must be exactly one."""
    keys = set(parent) | set(child)
    return sorted(
        key for key in keys if parent.get(key) != child.get(key))


def run_experiment(experiment_id, parent_config, value,
                   rows=None, variable=None):
    """Run one single-variable step from parent_config."""
    parent, default_variable, _ = EXPERIMENTS[experiment_id]
    variable = variable or default_variable
    config = dict(parent_config)
    if variable is not None and variable != "corpus":
        config[variable] = value
    diff = single_variable_diff(parent_config, config)
    if variable == "corpus":
        if rows is None:
            raise ValueError(
                f"{experiment_id}: corpus variant rows required")
        diff = ["corpus"]
    elif experiment_id != "EXP-0" and len(diff) != 1:
        raise ValueError(
            f"{experiment_id}: expected one variable, got {diff}")
    metrics, _ = run_dev_cv(
        rows if rows is not None else load_dev_cv(), config)
    return {
        "experiment": experiment_id,
        "parent": parent,
        "variable": variable,
        "value": value if not isinstance(value, tuple)
        else list(value),
        "diff": diff,
        "metrics": metrics,
    }


def main(argv):
    if len(argv) < 2:
        print("usage: ablation_runner.py EXP-0 [value-json] "
              "[--out PATH]", file=sys.stderr)
        return 2
    experiment_id = argv[1]
    value = json.loads(argv[2]) if len(argv) > 2 \
        and not argv[2].startswith("--") else None
    if isinstance(value, list):
        value = tuple(value)
    result = run_experiment(experiment_id, BASE_CONFIG, value)
    print(json.dumps(result, indent=1, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
