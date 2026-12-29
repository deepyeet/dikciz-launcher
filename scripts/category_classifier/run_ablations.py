#!/usr/bin/env python3
"""CL-9/CL-10 single-variable ablations EXP-0..EXP-16.

Dev-CV only (category-dev-cv-v1.json, 5 developer-grouped
folds); this module never reads locked/phone/v2/v3 rows.
Ingested appfilter/fdroid files are read only to join
main_act classes and Wallet categories onto Dev-CV rows.

Pre-registered selection objective (plan section 7.4):
tier 2 = OOF bucket precision >= 0.88 and leaf >= 0.76
and (ECE <= 0.08 when hierarchical probabilities exist,
the G-6 gate),
tier 1 = bucket >= 0.85, else tier 0. Within tier 2/1
maximise coverage, then bucket Wilson lower bound, then
leaf precision. Within tier 0 maximise bucket Wilson
lower bound first (coverage at a failing precision is
not a win), then coverage.

Adaptations from the plan text, recorded in the output:
- EXP-0 is DW-6 hyperparameters with post-hoc pruning
  (prune_in_loop=False); EXP-6 toggles in-loop pruning.
- Dev-CV alias rows already carry display names (CL-4),
  so EXP-5 strips them from training rows only and
  validates on the realistic labelled regime.
- EXP-8 caps S1 training rows per domain within Dev-CV
  (12/24/36 vs uncapped); validation rows never change,
  so no locked/phone leakage is possible.
- EXP-9 relabels Wallet-category S1 training rows to
  the old payments_wallet mapping vs the audited split.
- EXP-15: Dev-CV carries no icon statistics, so the
  icon prior cannot move Dev-CV metrics; identical
  metrics are recorded and the plan rule applies
  (no measured lift -> icon weights zero).
- Margin/tau sweeps reuse OOF score vectors from the
  same fold models; training does not depend on the
  threshold, so this is exact, not an approximation.
"""
import argparse
import collections
import hashlib
import json
import math
import multiprocessing
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from train_category_classifier import (  # noqa: E402
    DOMAINS, PURPOSE_PROJECTION, matches_encryption,
    pooled_buckets, prune_quantise, quantised_model,
    row_features, train_model, wilson,
)

ROOT = pathlib.Path(__file__).resolve().parents[2]
DEV_CV = (ROOT / "app/src/testDikcizDebug/resources"
          / "category-dev-cv-v1.json")
OUT = ROOT / ".testing/classifier-dec29/ablations.json"
SEED = 20261229

BASE = {
    "epochs": 80, "l2": 0.001, "l1": 0.0,
    "desc_dropout": 0.50, "margin": 2.0, "tau": None,
    "min_bucket_prob": 0.0, "prune_in_loop": False,
    "family_caps": False, "ablate": [],
    "alias_names": True, "fdroid_cap": None,
    "wallet_split": True, "balance": False,
    "aug_alpha": 0.0, "icon_cap": 0.12, "seed": SEED,
}

_ROWS = []
_FEATURES = {}
_ALIAS_NONE_FEATURES = {}
_WALLET_PACKAGES = set()
_AUG_ROWS = []


def _load(ingested):
    global _ROWS, _FEATURES, _ALIAS_NONE_FEATURES
    global _WALLET_PACKAGES
    if "locked" in str(DEV_CV) or "test-v" in str(DEV_CV):
        raise ValueError("refusing locked path")
    _ROWS = json.loads(DEV_CV.read_text(encoding="utf-8"))["rows"]
    appfilter = {}
    wallet = set()
    if ingested:
        ingested = pathlib.Path(ingested)
        for row in json.loads(
                (ingested / "appfilter.json").read_text(
                    encoding="utf-8"))["rows"]:
            appfilter[row["packageName"].lower()] = row.get(
                "mainActivity")
        for row in json.loads(
                (ingested / "fdroid.json").read_text(
                    encoding="utf-8"))["rows"]:
            if any("Wallet" in category
                   for category in row.get("categories", [])):
                wallet.add(row["packageName"].lower())
    _WALLET_PACKAGES = wallet
    for row in _ROWS:
        joined = dict(row)
        joined["mainActivityClass"] = appfilter.get(
            row["packageName"].lower())
        _FEATURES[row["packageName"]] = row_features(joined)
        if row["source"] == "S0-aliases":
            stripped = dict(joined)
            stripped["name"] = ""
            _ALIAS_NONE_FEATURES[row["packageName"]] = \
                row_features(stripped)


def _filtered(features, ablate):
    if not ablate:
        return features
    kept = set()
    for feature in features:
        family = feature.split(":", 1)[0]
        if family in ablate:
            continue
        if "unicode" in ablate and (
                family == "cjk"
                or (family in ("label", "char")
                    and not feature.isascii())):
            continue
        kept.add(feature)
    return kept


def _train_rows(config, fold):
    rows = [row for row in _ROWS if row["fold"] != fold]
    if config["fdroid_cap"] is not None:
        cap = config["fdroid_cap"]
        by_domain = collections.defaultdict(list)
        rest = []
        for row in rows:
            if row["source"] == "S1-fdroid":
                by_domain[row["domain"]].append(row)
            else:
                rest.append(row)
        rows = rest
        for domain_rows in by_domain.values():
            domain_rows.sort(key=lambda row: hashlib.sha256(
                row["packageName"].encode()).hexdigest())
            rows.extend(domain_rows[:cap])
    weights = {}
    if config["balance"]:
        counts = collections.Counter(
            row["domain"] for row in rows)
        median = sorted(counts.values())[len(counts) // 2]
        weights = {
            domain: math.sqrt(median / count)
            for domain, count in counts.items()
        }
    fit = []
    for row in rows:
        if (not config["alias_names"]
                and row["packageName"] in _ALIAS_NONE_FEATURES):
            features = _ALIAS_NONE_FEATURES[row["packageName"]]
        else:
            features = _FEATURES[row["packageName"]]
        domain = row["domain"]
        if (not config["wallet_split"]
                and row["packageName"].lower()
                in _WALLET_PACKAGES):
            domain = "payments_wallet"
        fit.append((
            _filtered(features, config["ablate"]), domain,
            weights.get(row["domain"], 1.0)))
    if config["aug_alpha"] > 0 and _AUG_ROWS:
        real_weight = collections.Counter()
        for row in rows:
            real_weight[row["domain"]] += weights.get(
                row["domain"], 1.0)
        aug_by_domain = collections.Counter(
            row["domain"] for row in _AUG_ROWS)
        for row in _AUG_ROWS:
            weight = (config["aug_alpha"]
                      * real_weight[row["domain"]]
                      / aug_by_domain[row["domain"]])
            fit.append((
                _filtered(row_features(row), config["ablate"]),
                row["domain"], weight))
    return fit


def _fold_task(task):
    config_id, config, fold = task
    fit = _train_rows(config, fold)
    model = train_model(
        fit, config["l2"], l1=config["l1"],
        epochs=config["epochs"],
        desc_dropout=config["desc_dropout"],
        seed=config["seed"])
    norm = math.sqrt(sum(
        weight * weight
        for weights in model.weights for weight in weights))
    pruned_bytes = None
    kept_features = None
    if config["prune_in_loop"]:
        asset, info = prune_quantise(
            model, config["margin"], version=2,
            bucket_temperature=config["tau"],
            min_bucket_prob=config["min_bucket_prob"],
            family_caps=({"char": 0.30, "desc": 0.12}
                         if config["family_caps"] else None),
            char_min_df=3 if config["family_caps"] else 0,
            icon_weights=({} if config["icon_cap"] == 0
                          else None),
            icon_cap=config["icon_cap"])
        pruned_bytes = len(json.dumps(
            asset, sort_keys=True, separators=(",", ":"),
            ensure_ascii=False).encode("utf-8"))
        kept_features = info["keptFeatures"]
        model = quantised_model(asset)
    oof = []
    for row in _ROWS:
        if row["fold"] != fold:
            continue
        features = _filtered(
            _FEATURES[row["packageName"]], config["ablate"])
        features = {f for f in features
                    if not f.startswith("desc:")}
        known = [f for f in features if f in model.index]
        text = {f for f in features
                if not f.startswith("perm:")}
        text_known = [f for f in text if f in model.index]
        oof.append({
            "packageName": row["packageName"],
            "domain": row["domain"],
            "fold": fold,
            "scores": model.scores(features),
            "textScores": model.scores(text),
            "known": bool(known),
            "textKnown": bool(text_known),
            "encryption": matches_encryption(
                row.get("name") or "", row["packageName"]),
        })
    return {
        "configId": config_id, "fold": fold, "oof": oof,
        "prunedBytes": pruned_bytes,
        "keptFeatures": kept_features,
        "weightNorm": norm,
        "trainRows": len(fit),
    }


def run_configs(configs, processes=8):
    """configs: {id: config}; returns {id: fold results}."""
    tasks = [
        (config_id, config, fold)
        for config_id, config in configs.items()
        for fold in range(5)
    ]
    with multiprocessing.Pool(processes) as pool:
        results = pool.map(_fold_task, tasks)
    grouped = collections.defaultdict(list)
    for result in results:
        grouped[result["configId"]].append(result)
    for folds in grouped.values():
        folds.sort(key=lambda item: item["fold"])
    return dict(grouped)


def predict_oof(entry, margin, tau=None, min_bucket_prob=0.0):
    """Mirror guarded_predict from OOF score vectors."""
    hit = None
    top_prob = None
    if entry["known"] and entry["textKnown"]:
        scores = entry["scores"]
        if tau is not None:
            pooled = pooled_buckets(scores, tau)
            text_pooled = pooled_buckets(
                entry["textScores"], tau)
            ranked = sorted(
                pooled.items(), key=lambda kv: -kv[1])
            top_bucket, top_prob = ranked[0]
            delta = tau * (math.log(top_prob)
                           - math.log(ranked[1][1]))
            text_top = max(
                text_pooled.items(), key=lambda kv: kv[1])[0]
            if (delta >= margin
                    and top_prob >= min_bucket_prob
                    and text_top == top_bucket):
                hit = max(
                    (d for d in DOMAINS
                     if PURPOSE_PROJECTION[d] == top_bucket),
                    key=lambda d: scores[DOMAINS.index(d)])
        else:
            ranked = sorted(
                range(len(DOMAINS)), key=lambda i: -scores[i])
            gap = scores[ranked[0]] - scores[ranked[1]]
            text_scores = entry["textScores"]
            text_best = max(
                range(len(DOMAINS)),
                key=lambda i: text_scores[i])
            if (gap >= margin
                    and PURPOSE_PROJECTION[DOMAINS[text_best]]
                    == PURPOSE_PROJECTION[DOMAINS[ranked[0]]]):
                hit = DOMAINS[ranked[0]]
    if entry["encryption"]:
        if hit is None or PURPOSE_PROJECTION[hit] == "Finance":
            return "password_auth", top_prob
    return hit, top_prob


def metrics(oof, margin, tau=None, min_bucket_prob=0.0):
    covered = leaf = bucket = wrong_finance = 0
    finance = finance_covered = 0
    ece_bins = [[0, 0.0, 0] for _ in range(10)]
    for entry in oof:
        predicted, top_prob = predict_oof(
            entry, margin, tau, min_bucket_prob)
        is_finance = PURPOSE_PROJECTION[entry["domain"]] \
            == "Finance"
        finance += is_finance
        if predicted is None:
            continue
        covered += 1
        finance_covered += is_finance
        leaf += predicted == entry["domain"]
        correct = PURPOSE_PROJECTION[predicted] == \
            PURPOSE_PROJECTION[entry["domain"]]
        bucket += correct
        wrong_finance += (
            PURPOSE_PROJECTION[predicted] == "Finance"
            and not is_finance)
        if top_prob is not None:
            slot = min(9, int(top_prob * 10))
            ece_bins[slot][0] += 1
            ece_bins[slot][1] += top_prob
            ece_bins[slot][2] += correct
    ece = None
    if covered and any(slot[0] for slot in ece_bins):
        ece = round(sum(
            slot[0] / covered
            * abs(slot[1] / slot[0] - slot[2] / slot[0])
            for slot in ece_bins if slot[0]), 4)
    return {
        "n": len(oof), "covered": covered,
        "coverage": round(covered / len(oof), 4) if oof else 0,
        "leafPrecision": round(leaf / covered, 4)
        if covered else 0,
        "bucketPrecision": round(bucket / covered, 4)
        if covered else 0,
        "bucketWilson95": wilson(bucket, covered),
        "leafWilson95": wilson(leaf, covered),
        "financeCoverage": round(
            finance_covered / finance, 4) if finance else 0,
        "wronglyShownAsFinance": wrong_finance,
        "ece": ece,
    }


def objective(result):
    bucket = result["bucketPrecision"]
    leaf = result["leafPrecision"]
    ece_ok = result.get("ece") is None or result["ece"] <= 0.08
    tier = 2 if bucket >= 0.88 and leaf >= 0.76 and ece_ok \
        else 1 if bucket >= 0.85 else 0
    if tier:
        return (tier, result["coverage"],
                result["bucketWilson95"][0], leaf)
    return (tier, result["bucketWilson95"][0],
            result["coverage"], leaf)


def _oof(folds):
    return [entry for fold in folds for entry in fold["oof"]]


def _record(experiment, parent, variable, value, config,
            folds, margin=None, tau="config",
            min_bucket_prob=None):
    result = metrics(
        _oof(folds),
        config["margin"] if margin is None else margin,
        config["tau"] if tau == "config" else tau,
        config["min_bucket_prob"]
        if min_bucket_prob is None else min_bucket_prob)
    result["prunedBytes"] = max(
        (fold["prunedBytes"] or 0) for fold in folds) or None
    result["keptFeatures"] = folds[0]["keptFeatures"]
    result["trainRowsPerFold"] = [
        fold["trainRows"] for fold in folds]
    result["foldWeightNorms"] = [
        round(fold["weightNorm"], 4) for fold in folds]
    return {
        "experiment": experiment, "parent": parent,
        "variable": variable, "value": value,
        "config": config, "metrics": result,
    }


def _variant(base, **changes):
    config = dict(base)
    config.update(changes)
    return config


def _best(records):
    return max(records, key=lambda r: objective(r["metrics"]))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--ingested-dir",
        default="/home/muse/workspace/dev/dec29-classifier"
        "/ingested")
    parser.add_argument("--out", default=str(OUT))
    parser.add_argument("--processes", type=int, default=8)
    parser.add_argument(
        "--augmentation",
        default=str(pathlib.Path(__file__).parent
                    / "augmentation-v2.json"),
        help="EXP-16 rows; absent file skips EXP-16")
    args = parser.parse_args(argv)
    _load(args.ingested_dir)
    records = []
    notes = []

    # Stage 1: EXP-0..8 single-variable configs.
    stage1 = {
        "EXP-0": BASE,
        "EXP-1-40": _variant(BASE, epochs=40),
        "EXP-1-120": _variant(BASE, epochs=120),
        "EXP-2-0.0003": _variant(BASE, l2=0.0003),
        "EXP-2-0.003": _variant(BASE, l2=0.003),
        "EXP-2-0.01": _variant(BASE, l2=0.01),
        "EXP-4-0.35": _variant(BASE, desc_dropout=0.35),
        "EXP-4-0.65": _variant(BASE, desc_dropout=0.65),
        "EXP-4-0.85": _variant(BASE, desc_dropout=0.85),
        "EXP-5-none": _variant(BASE, alias_names=False),
        "EXP-6": _variant(BASE, prune_in_loop=True),
        "EXP-7": _variant(BASE, prune_in_loop=True,
                          family_caps=True),
        "EXP-8-12": _variant(BASE, fdroid_cap=12),
        "EXP-8-24": _variant(BASE, fdroid_cap=24),
        "EXP-8-36": _variant(BASE, fdroid_cap=36),
    }
    folds = run_configs(stage1, args.processes)
    exp0 = _record("EXP-0", None, None, None, BASE,
                   folds["EXP-0"])
    records.append(exp0)
    exp1 = [exp0] + [
        _record("EXP-1", "EXP-0", "epochs", value,
                stage1[f"EXP-1-{value}"], folds[f"EXP-1-{value}"])
        for value in (40, 120)]
    records.extend(exp1[1:])
    exp1_best = _best(exp1)
    exp2 = [exp0] + [
        _record("EXP-2", "EXP-0", "l2", value,
                stage1[f"EXP-2-{value}"], folds[f"EXP-2-{value}"])
        for value in (0.0003, 0.003, 0.01)]
    records.extend(exp2[1:])
    exp2_best = _best(exp2)
    # EXP-3: margin grid reusing EXP-2 best fold scores,
    # plus the l2=0.01 diagnostic at its best margin.
    margins = [round(0.4 + 0.1 * i, 2) for i in range(29)]
    best_l2_id = ("EXP-0" if exp2_best["value"] is None
                  else f"EXP-2-{exp2_best['value']}")
    exp3 = []
    for margin in margins:
        record = _record(
            "EXP-3", "EXP-2", "margin", margin,
            _variant(stage1[best_l2_id], margin=margin),
            folds[best_l2_id], margin=margin)
        exp3.append(record)
    records.extend(exp3)
    exp3_best = _best(exp3)
    diagnostic = _best([
        _record("EXP-3-diagnostic", "EXP-2", "margin", margin,
                _variant(stage1["EXP-2-0.01"], margin=margin),
                folds["EXP-2-0.01"], margin=margin)
        for margin in margins])
    records.append(diagnostic)
    exp4 = [exp0] + [
        _record("EXP-4", "EXP-0", "desc_dropout", value,
                stage1[f"EXP-4-{value}"], folds[f"EXP-4-{value}"])
        for value in (0.35, 0.65, 0.85)]
    records.extend(exp4[1:])
    exp4_best = _best(exp4)
    exp5_none = _record(
        "EXP-5", "EXP-0", "alias_names_train", False,
        stage1["EXP-5-none"], folds["EXP-5-none"])
    records.append(exp5_none)
    exp6 = _record("EXP-6", "EXP-0", "prune_in_loop", True,
                   stage1["EXP-6"], folds["EXP-6"])
    records.append(exp6)
    exp7 = _record("EXP-7", "EXP-6", "family_caps", True,
                   stage1["EXP-7"], folds["EXP-7"])
    records.append(exp7)
    exp8 = [exp0] + [
        _record("EXP-8", "EXP-0", "fdroid_cap", value,
                stage1[f"EXP-8-{value}"], folds[f"EXP-8-{value}"])
        for value in (12, 24, 36)]
    records.extend(exp8[1:])
    exp8_best = _best(exp8)
    cap_winner = exp8_best["config"]["fdroid_cap"]

    # Stage 2: EXP-9/10 from the EXP-8 winner, then B1.
    exp8_config = _variant(BASE, fdroid_cap=cap_winner)
    stage2 = {
        "EXP-9-old": _variant(exp8_config, wallet_split=False),
        "EXP-10": _variant(exp8_config, balance=True),
    }
    folds2 = run_configs(stage2, args.processes)
    exp9_old = _record(
        "EXP-9", "EXP-8", "wallet_split", False,
        stage2["EXP-9-old"], folds2["EXP-9-old"])
    records.append(exp9_old)
    wallet_winner = objective(exp8_best["metrics"]) >= \
        objective(exp9_old["metrics"])
    exp10 = _record("EXP-10", "EXP-9", "balance", True,
                    stage2["EXP-10"], folds2["EXP-10"])
    records.append(exp10)
    balance_winner = objective(exp10["metrics"]) > \
        objective(exp8_best["metrics"])
    b1_config = {
        **BASE,
        "epochs": exp1_best["config"]["epochs"],
        "l2": exp2_best["config"]["l2"],
        "margin": exp3_best["value"],
        "desc_dropout": exp4_best["config"]["desc_dropout"],
        "alias_names": objective(exp0["metrics"]) >=
        objective(exp5_none["metrics"]),
        "prune_in_loop": True,
        "family_caps": objective(exp7["metrics"]) >=
        objective(exp6["metrics"]),
        "fdroid_cap": cap_winner,
        "wallet_split": wallet_winner,
        "balance": balance_winner,
    }
    folds_b1 = run_configs({"B1": b1_config}, args.processes)
    b1 = _record("B1", "EXP-1..10", "combined_winners",
                 None, b1_config, folds_b1["B1"])
    records.append(b1)
    # The EXP-3 margin was selected on unpruned scores;
    # transferring it across the pruning cliff is the H3
    # failure mode. Recalibrate the operating point on
    # B1 pruned OOF scores (plan section 7.4) and keep
    # whichever B1 record the objective prefers.
    recalibrated = _best([
        _record("B1-recalibrated", "B1", "margin", margin,
                _variant(b1_config, margin=margin),
                folds_b1["B1"], margin=margin)
        for margin in margins])
    records.append(recalibrated)
    if objective(recalibrated["metrics"]) > objective(
            b1["metrics"]):
        b1 = recalibrated
        b1_config = dict(recalibrated["config"])
        notes.append(
            "B1 margin recalibrated on pruned OOF scores "
            "to %s (transferred EXP-3 margin collapsed "
            "coverage across pruning)." % b1_config["margin"])
    # Fallback candidates must be shippable configs:
    # the shipped model is pruned+quantised, so an
    # unpruned single (e.g. EXP-3) cannot be B1 however
    # good its unpruned OOF looks (H3 pruning cliff).
    singles = [exp6, exp7]
    if objective(b1["metrics"]) < objective(
            _best(singles)["metrics"]):
        notes.append(
            "B1 combined winners did not beat the best "
            "pruned single-variable record; B1 falls back "
            "to that config for EXP-11..16.")
        b1_config = dict(_best(singles)["config"])
        b1_config["margin"] = exp3_best["value"] \
            if b1_config["l2"] == exp2_best["config"]["l2"] \
            else b1_config["margin"]
        folds_b1 = run_configs(
            {"B1-fallback": b1_config}, args.processes)
        b1 = _record("B1-fallback", "B1", "fallback", None,
                     b1_config, folds_b1["B1-fallback"])
        records.append(b1)
    b1_folds = folds_b1[list(folds_b1)[0]]

    # EXP-11: tau sweep on B1 fold scores. Margin and
    # p_min are operating-point selection (plan 7.4),
    # swept per tau; fixed-margin metrics also recorded.
    exp11 = []
    for tau in (0.6, 0.8, 1.0, 1.25):
        candidates = []
        for margin in [round(0.1 * i, 2) for i in range(33)]:
            for p_min in (0.0, 0.3, 0.4, 0.5, 0.6):
                result = metrics(
                    _oof(b1_folds), margin, tau, p_min)
                candidates.append((objective(result), margin,
                                   p_min, result))
        _, margin, p_min, _ = max(candidates)
        record = _record(
            "EXP-11", "B1", "tau", tau,
            _variant(b1_config, tau=tau, margin=margin,
                     min_bucket_prob=p_min),
            b1_folds, margin=margin, tau=tau,
            min_bucket_prob=p_min)
        record["metricsAtB1Margin"] = metrics(
            _oof(b1_folds), b1_config["margin"], tau, 0.0)
        exp11.append(record)
    records.extend(exp11)
    exp11_best = _best(exp11)
    hierarchical = objective(exp11_best["metrics"]) > \
        objective(b1["metrics"])
    prev_config = dict(
        exp11_best["config"] if hierarchical else b1_config)
    prev_folds = b1_folds
    prev_record = exp11_best if hierarchical else b1
    notes.append(
        "Hierarchical pooling adopted" if hierarchical
        else "Hierarchical pooling did not beat flat B1; "
        "flat margin retained.")

    # EXP-12..14: family ablations from prev winner.
    family_experiments = [
        ("EXP-12", "pkg_sub", ["pkg_sub"]),
        ("EXP-13", "unicode_cjk", ["unicode"]),
        ("EXP-14", "main_act", ["main_act"]),
    ]
    stage3 = {
        experiment: _variant(
            prev_config,
            ablate=sorted(set(prev_config["ablate"]) | set(families)))
        for experiment, _, families in family_experiments
    }
    folds3 = run_configs(stage3, args.processes)
    for experiment, variable, _ in family_experiments:
        record = _record(
            experiment, prev_record["experiment"],
            f"ablate_{variable}", True,
            stage3[experiment], folds3[experiment])
        records.append(record)
        if objective(record["metrics"]) > objective(
                prev_record["metrics"]):
            notes.append(
                f"{experiment}: ablating {variable} beat "
                "keeping it; family dropped.")
            prev_config = dict(stage3[experiment])
            prev_folds = folds3[experiment]
            prev_record = record
        else:
            notes.append(
                f"{experiment}: keeping {variable} "
                "(ablation did not beat prev winner).")

    # EXP-15: icon prior, unmeasurable on Dev-CV.
    exp15 = _record(
        "EXP-15", prev_record["experiment"], "icon_cap", 0.0,
        _variant(prev_config, icon_cap=0.0), prev_folds)
    exp15["note"] = (
        "Dev-CV has no icon statistics; metrics identical "
        "by construction. Plan rule: no measured lift -> "
        "icon weights zero in the candidate model.")
    records.append(exp15)
    prev_config = _variant(prev_config, icon_cap=0.0)

    # EXP-16: augmentation alpha sweep (CL-10 rows).
    aug_path = pathlib.Path(args.augmentation)
    if aug_path.is_file():
        global _AUG_ROWS
        data = json.loads(aug_path.read_text(encoding="utf-8"))
        _AUG_ROWS = [{
            "packageName": row.get("packageName"),
            "domain": row["domain"], "name": row["name"],
            "description": row.get("description", ""),
            "aliasTerms": [], "summary": None,
            "permissions": row.get("permissions", []),
            "mainActivityClass": row.get("mainActivityClass"),
        } for row in data["rows"]]
        stage4 = {
            f"EXP-16-{alpha}": _variant(
                prev_config, aug_alpha=alpha)
            for alpha in (0.05, 0.10, 0.20, 0.30)
        }
        folds4 = run_configs(stage4, args.processes)
        exp16 = [_record(
            "EXP-16", "EXP-15", "aug_alpha", 0.0,
            prev_config, prev_folds)]
        for alpha in (0.05, 0.10, 0.20, 0.30):
            exp16.append(_record(
                "EXP-16", "EXP-15", "aug_alpha", alpha,
                stage4[f"EXP-16-{alpha}"],
                folds4[f"EXP-16-{alpha}"]))
        records.extend(exp16)
        exp16_best = _best(exp16)
        prev_config = dict(exp16_best["config"])
        prev_record = exp16_best
        notes.append(
            f"EXP-16 alpha winner {exp16_best['value']}.")
    else:
        notes.append("EXP-16 skipped: augmentation-v2 absent.")

    # Final operating-point recalibration (plan 7.4):
    # sweep margin/p_min on the final config OOF scores
    # at the winning tau; keep it only if it improves
    # the objective over the inherited threshold.
    final_folds = prev_folds
    if prev_record["experiment"] == "EXP-16" and prev_config["aug_alpha"] > 0:
        final_folds = folds4["EXP-16-%s" % prev_config["aug_alpha"]]
    recal = []
    for margin in [round(0.1 * i, 2) for i in range(33)]:
        for p_min in (0.0, 0.3, 0.4, 0.5, 0.6):
            recal.append(_record(
                "FINAL-recalibrated", prev_record["experiment"],
                "margin_pmin", [margin, p_min],
                _variant(prev_config, margin=margin,
                         min_bucket_prob=p_min),
                final_folds, margin=margin,
                min_bucket_prob=p_min))
    recal_best = _best(recal)
    records.append(recal_best)
    if objective(recal_best["metrics"]) > objective(
            prev_record["metrics"]):
        prev_config = dict(recal_best["config"])
        prev_record = recal_best
        notes.append(
            "Final margin/p_min recalibrated on OOF to "
            "%s/%s." % (prev_config["margin"],
                        prev_config["min_bucket_prob"]))
    output = {
        "version": 1, "seed": SEED,
        "devCvRows": len(_ROWS),
        "objective": "tier2 bucket>=0.88 leaf>=0.76 ece<=0.08, "
        "tier1 bucket>=0.85; max coverage then Wilson low",
        "notes": notes,
        "winners": {
            "epochs": exp1_best["config"]["epochs"],
            "l2": exp2_best["config"]["l2"],
            "margin": exp3_best["value"],
            "descDropout": exp4_best["config"]["desc_dropout"],
            "aliasNames": b1_config["alias_names"],
            "familyCaps": b1_config["family_caps"],
            "fdroidCap": cap_winner,
            "walletSplit": wallet_winner,
            "balance": balance_winner,
            "hierarchical": hierarchical,
            "finalConfig": prev_config,
            "finalRecord": prev_record["experiment"],
            "finalMetrics": prev_record["metrics"],
            "exp0Metrics": exp0["metrics"],
            "b1Metrics": b1["metrics"],
        },
        "records": records,
    }
    out = pathlib.Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(
        output, indent=1, sort_keys=True) + "\n",
        encoding="utf-8")
    print(json.dumps(output["winners"], indent=1,
                     sort_keys=True))
    print(f"wrote {out} ({len(records)} records)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
