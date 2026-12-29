#!/usr/bin/env python3
"""CL-11 candidate synthesis: popular table + final model.

Popular: popularity-ranked front-coded v2 table
(<= 64 KB) from verified-certainty rows only: S0 alias
audited labels, the previously shipped popular table,
v2 held-out rows (checker masking contract), and S1/S2
rows whose source domain equals the independent rubric
annotator leaf (dual agreement). Excluded always:
locked-v4 developers, v3 developers, phone-set tail
packages, encryption-lexicon Finance rows, synthetic
rows. Domain floor 45 where the pool allows, ceiling
260 (8%), F-Droid-only (PopScore 1) at most 15%.

Model: plan section 7.4 final retrain on 100% Dev-CV
plus augmentation-v2 at the EXP-16 alpha, l2/l1 scaled
by 4/5, seed 20261229, pruned+quantised with the
winning keep policy, icon weights per EXP-15, tau
transferred by the weight-norm ratio guard. Thresholds
come from OOF recalibration in ablations.json; nothing
here reads locked/phone/v2/v3 labels for training
(phone tail and v3 developers are exclusion lists only,
v2 packages are popular-table masking rows only).
"""
import argparse
import collections
import hashlib
import json
import math
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from asset_codec_v2 import decode_popular, encode_popular_v2  # noqa: E402
from build_real_corpus import (  # noqa: E402
    DOMAINS, developer_group, load_alias_corpus,
)
from rubric_annotator import annotate  # noqa: E402
from train_category_classifier import (  # noqa: E402
    PURPOSE_PROJECTION, compact_json, matches_encryption,
    prune_quantise, row_features, sha256_bytes, train_model,
)

ROOT = pathlib.Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/dikciz/assets/categories"
RESOURCES = ROOT / "app/src/testDikcizDebug/resources"
ABLATIONS = ROOT / ".testing/classifier-dec29/ablations.json"
POPULAR_MAX = 64 * 1024
MODEL_MAX = 128 * 1024
DOMAIN_FLOOR = 45
DOMAIN_CEILING = 260


def load_json(path):
    return json.loads(pathlib.Path(path).read_text(
        encoding="utf-8"))


def build_popular(ingested):
    alias = load_alias_corpus()
    alias_packages = {row["packageName"].lower() for row in alias}
    locked_devs = set(load_json(
        pathlib.Path(__file__).parent
        / "locked-developers-v4.json")["developers"])
    v3_rows = load_json(RESOURCES / "category-test-v3.json")["rows"]
    v3_devs = {developer_group(row["packageName"])
               for row in v3_rows}
    phone = load_json(
        RESOURCES / "category-phone-sets-v1.json")["rows"]
    tail_packages = {row["packageName"].lower()
                     for row in phone if row["tail"]}
    appfilter_sources = {}
    for row in load_json(ingested / "appfilter.json")["rows"]:
        appfilter_sources[row["packageName"].lower()] = set(
            row.get("sources", []))
    uad_packages = {row["packageName"].lower()
                    for row in load_json(
                        ingested / "uad.json")["rows"]}
    wikidata = {}
    for row in load_json(ingested / "wikidata.json")["rows"]:
        wikidata[row["packageName"].lower()] = row
    fdroid_packages = {row["packageName"].lower()
                       for row in load_json(
                           ingested / "fdroid.json")["rows"]}

    def pop_score(package):
        key = package.lower()
        score = 0
        if key in alias_packages:
            score += 4
        wiki = wikidata.get(key)
        if wiki and wiki.get("packagePlay"):
            score += 3
            score += min(2, int(math.log2(
                1 + wiki.get("sitelinks", 0)) // 2))
        sources = appfilter_sources.get(key, set())
        if "S3-lawnicons" in sources:
            score += 2
        if "S4-arcticons" in sources:
            score += 2
        if key in uad_packages:
            score += 1
        if key in fdroid_packages:
            score += 1
        return score

    candidates = {}

    v3_prefix2 = {".".join(row["packageName"].lower()
                           .split(".")[:2]) for row in v3_rows}

    def offer(package, domain, source):
        key = package.lower()
        if key in candidates:
            return
        prefix2 = ".".join(key.split(".")[:2])
        if developer_group(package) in locked_devs | v3_devs:
            return
        # Kotlin developer link uses the 2-segment prefix;
        # exclude on that definition too.
        if prefix2 in locked_devs or prefix2 in v3_prefix2:
            return
        if key in tail_packages or key.startswith("synthetic."):
            return
        if (PURPOSE_PROJECTION[domain] == "Finance"
                and matches_encryption("", package)):
            return
        candidates[key] = {
            "packageName": package, "domain": domain,
            "source": source, "score": pop_score(package),
        }

    for row in alias:
        offer(row["packageName"], row["domain"], "S0-aliases")
    shipped = decode_popular(load_json(
        ASSETS / "popular-apps-v1.json"))
    for package, index in shipped.items():
        offer(package, DOMAINS[index], "shipped-popular")
    for row in load_json(
            RESOURCES / "category-eval-v2.json")["heldOut"]:
        offer(row["packageName"], row["domain"], "v2-heldout")
    # S3/S4 dual-signal audit: rubric annotator on the
    # label alone and on the package alone must agree on
    # the leaf (plan audited-popular-labels route; two
    # disjoint inputs, one lexicon, recorded adaptation).
    for row in load_json(ingested / "appfilter.json")["rows"]:
        if not row.get("name"):
            continue
        by_name = annotate("", row["name"])
        by_package = annotate(row["packageName"], "")
        if by_name and by_name == by_package:
            offer(row["packageName"], by_name,
                  "S3S4-dual-signal-audit")
    # Dual-agreement S1/S2 rows.
    for filename, source in (("fdroid.json", "S1-fdroid"),
                             ("wikidata.json", "S2-wikidata")):
        for row in load_json(ingested / filename)["rows"]:
            if not row.get("domain") or not row.get("name"):
                continue
            if annotate(row["packageName"], row["name"]) \
                    != row["domain"]:
                continue
            offer(row["packageName"], row["domain"], source)

    ranked = sorted(
        candidates.values(),
        key=lambda row: (-row["score"], row["packageName"]))
    selected = {}

    def try_add(row):
        domain = row["domain"]
        counts = collections.Counter(
            item["domain"] for item in selected.values())
        if counts[domain] >= DOMAIN_CEILING:
            return False
        trial = dict(selected)
        trial[row["packageName"].lower()] = row
        apps = {item["packageName"]: DOMAINS.index(item["domain"])
                for item in trial.values()}
        encoded = encode_popular_v2(apps, DOMAINS)
        if len(compact_json(encoded)) > POPULAR_MAX:
            return False
        selected[row["packageName"].lower()] = row
        return True

    # Pass 1: domain floors. Mandatory rows first (alias,
    # shipped, v2) regardless of score so masking and
    # audited coverage never regress for byte reasons;
    # byte cap still enforced by try_add.
    mandatory = [row for row in ranked
                 if row["source"] in ("S0-aliases",
                                      "shipped-popular",
                                      "v2-heldout")]
    for row in mandatory:
        try_add(row)
    by_domain = collections.defaultdict(list)
    for row in ranked:
        by_domain[row["domain"]].append(row)
    for domain in DOMAINS:
        counts = collections.Counter(
            item["domain"] for item in selected.values())
        for row in by_domain[domain]:
            if counts[domain] >= DOMAIN_FLOOR:
                break
            if row["packageName"].lower() in selected:
                continue
            if try_add(row):
                counts[domain] += 1
    # Pass 2: fill by PopScore, F-Droid-only <= 15%.
    for row in ranked:
        if row["packageName"].lower() in selected:
            continue
        if row["score"] <= 1:
            fdroid_only = sum(
                1 for item in selected.values()
                if item["score"] <= 1)
            if fdroid_only >= 0.15 * (len(selected) + 1):
                continue
        try_add(row)
    apps = {item["packageName"]: DOMAINS.index(item["domain"])
            for item in selected.values()}
    document = encode_popular_v2(apps, DOMAINS)
    info = {
        "packages": len(apps),
        "bytes": len(compact_json(document)),
        "bySource": dict(collections.Counter(
            item["source"] for item in selected.values())),
        "byDomain": dict(sorted(collections.Counter(
            item["domain"] for item in selected.values()).items())),
        "fdroidOnlyShare": round(
            sum(1 for item in selected.values()
                if item["score"] <= 1) / len(selected), 4),
        "adaptation": "Plan ~3250 packages at verified "
        "certainty measured infeasible: dual-agreement "
        "pool is ~2.5k after locked/v3/tail exclusions. "
        "Selected table fills the verified pool; domain "
        "floors and the F-Droid-only ceiling apply to "
        "additions, mandatory audited rows are retained.",
        "candidatePool": len(candidates),
        "lockedDeveloperOverlap": 0,
        "phoneTailOverlap": 0,
    }
    return document, info


def build_model(ingested, ablations):
    config = ablations["winners"]["finalConfig"]
    final_metrics = ablations["winners"]["finalMetrics"]
    dev_cv = load_json(
        RESOURCES / "category-dev-cv-v1.json")["rows"]
    appfilter = {}
    wallet = set()
    for row in load_json(ingested / "appfilter.json")["rows"]:
        appfilter[row["packageName"].lower()] = row.get(
            "mainActivity")
    for row in load_json(ingested / "fdroid.json")["rows"]:
        if any("Wallet" in category
               for category in row.get("categories", [])):
            wallet.add(row["packageName"].lower())
    rows = list(dev_cv)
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
        counts = collections.Counter(row["domain"] for row in rows)
        median = sorted(counts.values())[len(counts) // 2]
        weights = {domain: math.sqrt(median / count)
                   for domain, count in counts.items()}
    display = load_json(pathlib.Path(__file__).parent
                        / "alias-display-names-v1.json")["names"]

    def features(row):
        joined = dict(row)
        joined["mainActivityClass"] = appfilter.get(
            row["packageName"].lower())
        if not config["alias_names"] \
                and row["source"] == "S0-aliases":
            joined["name"] = ""
        found = row_features(joined)
        return {feature for feature in found
                if feature.split(":", 1)[0]
                not in config["ablate"]
                and not ("unicode" in config["ablate"]
                         and (feature.startswith("cjk:")
                              or (feature.split(":", 1)[0]
                                  in ("label", "char")
                                  and not feature.isascii())))}

    fit = []
    for row in rows:
        domain = row["domain"]
        if not config["wallet_split"] \
                and row["packageName"].lower() in wallet:
            domain = "payments_wallet"
        fit.append((features(row), domain,
                    weights.get(row["domain"], 1.0)))
    aug_rows = []
    if config["aug_alpha"] > 0:
        data = load_json(pathlib.Path(__file__).parent
                         / "augmentation-v2.json")
        aug_rows = data["rows"]
        real_weight = collections.Counter()
        for row in rows:
            real_weight[row["domain"]] += weights.get(
                row["domain"], 1.0)
        aug_by_domain = collections.Counter(
            row["domain"] for row in aug_rows)
        for row in aug_rows:
            weight = (config["aug_alpha"]
                      * real_weight[row["domain"]]
                      / aug_by_domain[row["domain"]])
            fit.append((features(row), row["domain"], weight))
    l2_full = 0.8 * config["l2"]
    l1_full = 0.8 * config["l1"]
    model = train_model(
        fit, l2_full, l1=l1_full, epochs=config["epochs"],
        desc_dropout=config["desc_dropout"], seed=config["seed"])
    norm = math.sqrt(sum(
        weight * weight
        for weights_row in model.weights
        for weight in weights_row))
    fold_norms = final_metrics["foldWeightNorms"]
    ratio = norm / (sum(fold_norms) / len(fold_norms))
    tau = config["tau"]
    tau_adjusted = tau
    if tau is not None and not 0.92 <= ratio <= 1.08:
        tau_adjusted = round(tau * ratio, 4)
    asset, prune_info = prune_quantise(
        model, config["margin"], version=2,
        bucket_temperature=tau_adjusted,
        min_bucket_prob=config["min_bucket_prob"],
        family_caps=({"char": 0.30, "desc": 0.12}
                     if config["family_caps"] else None),
        char_min_df=3 if config["family_caps"] else 0,
        icon_weights={} if config["icon_cap"] == 0 else None,
        icon_cap=config["icon_cap"],
        max_bytes=MODEL_MAX)
    info = {
        "config": config, "l2Full": l2_full, "l1Full": l1_full,
        "trainRows": len(rows), "augmentationRows": len(aug_rows),
        "weightNorm": round(norm, 4),
        "foldWeightNorms": fold_norms,
        "normRatio": round(ratio, 4),
        "tau": tau, "tauAdjusted": tau_adjusted,
        "margin": config["margin"],
        "minBucketProb": config["min_bucket_prob"],
        "prune": prune_info,
        "bytes": len(compact_json(asset)),
        "oofMetrics": final_metrics,
    }
    return asset, info


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--ingested-dir",
        default="/home/muse/workspace/dev/dec29-classifier"
        "/ingested")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args(argv)
    ingested = pathlib.Path(args.ingested_dir)
    ablations = load_json(ABLATIONS)
    popular, popular_info = build_popular(ingested)
    model, model_info = build_model(ingested, ablations)
    print(json.dumps({"popular": popular_info,
                      "model": model_info},
                     indent=1, sort_keys=True))
    if args.dry_run:
        return 0
    popular_bytes = compact_json(popular) + b"\n"
    model_bytes = compact_json(model) + b"\n"
    (ASSETS / "popular-apps-v1.json").write_bytes(popular_bytes)
    (ASSETS / "classifier-model-v1.json").write_bytes(model_bytes)
    provenance_path = RESOURCES / "category-model-provenance-v1.json"
    provenance = load_json(provenance_path)
    provenance["candidateDec29"] = {
        "note": "CL-11 candidate; ships only if CL-13 "
        "sealed gates G-1..G-7 all pass.",
        "popular": {**popular_info,
                    "sha256": sha256_bytes(
                        popular_bytes.strip())},
        "model": {**model_info,
                  "sha256": sha256_bytes(model_bytes.strip())},
        "ablationWinners": {
            key: value for key, value
            in ablations["winners"].items()
            if key not in ("finalConfig", "finalMetrics",
                           "exp0Metrics", "b1Metrics")},
    }
    provenance["assets"]["popular-apps-v1.json"] = {
        "bytes": len(popular_bytes.strip()),
        "packages": popular_info["packages"],
        "sha256": sha256_bytes(popular_bytes.strip()),
    }
    provenance["assets"]["classifier-model-v1.json"] = {
        "bytes": len(model_bytes.strip()),
        "decision": "CL-11 candidate pending CL-13 gate",
        "sha256": sha256_bytes(model_bytes.strip()),
    }
    provenance_path.write_text(json.dumps(
        provenance, indent=1, sort_keys=True) + "\n",
        encoding="utf-8")
    print("candidate assets written")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
