#!/usr/bin/env python3
"""One-shot sealed v4a evaluation (CL-13, gates G-1..G-7).

Verifies the sealed file against the in-repo SHA-256
commitment, refuses to run if an evaluation record
already exists (Bonferroni attempt cap: v4a at 95% CI,
at most one pre-registered v5 retry at 97.5% CI after a
written postmortem), scores base vs candidate with
popular masked on the locked rows, and evaluates every
ship gate in plan section 5.3:

- G-1 auto-tier precision (masked v4a model tier, phone
  unmasked popular tier, phone tail model tier). The
  fixtures carry no manifest roles, so MANIFEST_AND_MODEL
  / EXPLICIT_MANIFEST_ROLE have no support; the model
  tier is the only tail evidence and is labelled as an
  approximation in the record.
- G-2a masked bucket precision, G-2b leaf + LifeContext
  + ActivityMode projections (parsed from
  DikcizTaxonomyAxis.kt, never transcribed), G-2c
  isolated model tier + developer-link/centroid tiers
  simulated on phone sets from the popular table.
- G-3 paired developer-cluster bootstrap coverage lift
  + phone tail / unmasked coverage.
- G-4 finance recovery, per-bucket coverage/precision.
- G-5 encryption veto (PGP fixture + v4a + phone),
  wrong-Finance, icon-only trigger rate.
- G-6 tier monotonicity on phone sets, ECE on Dev-CV
  OOF (from ablations.json) and on v4a.
- G-7 v2-254 / v3-491 historical non-regression.

shipNewModel is true only if every gate is a boolean
true. A failed gate is recorded honestly; nothing here
tunes on locked rows.
"""
import argparse
import collections
import hashlib
import json
import math
import pathlib
import random
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from asset_codec_v2 import decode_popular  # noqa: E402
from build_real_corpus import developer_group  # noqa: E402
from tokenizer_v2 import package_tokens, tokens  # noqa: E402
from train_category_classifier import (  # noqa: E402
    DOMAINS, PURPOSE_PROJECTION, guarded_predict,
    matches_encryption, pooled_buckets, quantised_model,
    row_features,
)

REGIME = "packageLabelPermissions"
RESOURCES = ROOT / "app/src/testDikcizDebug/resources"
ASSETS = ROOT / "app/src/dikciz/assets/categories"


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


def load_asset(path):
    asset = json.loads(pathlib.Path(path).read_text(
        encoding="utf-8"))
    return {
        "model": quantised_model(asset),
        "margin": asset["marginThreshold"],
        "tau": asset.get("bucketTemperature"),
        "minBucketProb": asset.get("minBucketProb", 0.0),
        "iconWeights": asset.get("iconWeights", {}),
        "iconCap": asset.get("iconTotalCap", 0.0),
        "sha256": hashlib.sha256(pathlib.Path(path)
                                 .read_bytes().strip()).hexdigest(),
    }


def load_popular(path):
    document = json.loads(pathlib.Path(path).read_text(
        encoding="utf-8"))
    return {package: DOMAINS[index]
            for package, index in decode_popular(document).items()}


def predict(asset, row):
    return guarded_predict(
        asset["model"], row, asset["margin"], REGIME,
        bucket_temperature=asset["tau"],
        min_bucket_prob=asset["minBucketProb"])


def top_bucket_prob(asset, row):
    if asset["tau"] is None:
        return None
    features = {f for f in row_features(row)
                if not f.startswith("desc:")}
    scores = asset["model"].scores(features)
    pooled = pooled_buckets(scores, asset["tau"])
    return max(pooled.values())


def summarise(rows, predictions, z, projections=None):
    covered = leaf = bucket = acceptable = wrong_finance = 0
    confusion = collections.Counter()
    leaf_confusion = collections.Counter()
    axis = {}
    if projections:
        for name in projections:
            axis[name] = [0, 0]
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
        if predicted != row["domain"]:
            leaf_confusion[(row["domain"], predicted)] += 1
        for name, table in (projections or {}).items():
            axis[name][0] += table[predicted] == table[row["domain"]]
            axis[name][1] += 1
    result = {
        "n": len(rows), "covered": covered,
        "coverage": round(covered / len(rows), 4) if rows else 0,
        "coverageWilson": wilson_z(covered, len(rows), z),
        "leafCorrect": leaf,
        "leafPrecision": round(leaf / covered, 4) if covered else 0,
        "leafWilson": wilson_z(leaf, covered, z),
        "bucketCorrect": bucket,
        "bucketPrecision": round(bucket / covered, 4)
        if covered else 0,
        "bucketWilson": wilson_z(bucket, covered, z),
        "acceptableCorrect": acceptable,
        "acceptablePrecision": round(acceptable / covered, 4)
        if covered else 0,
        "acceptableWilson": wilson_z(acceptable, covered, z),
        "wronglyShownAsFinance": wrong_finance,
        "bucketConfusion": {
            f"{a} -> {b}": count
            for (a, b), count in sorted(confusion.items())
            if a != b},
        "leafConfusionTop": {
            f"{a} -> {b}": count
            for (a, b), count in leaf_confusion.most_common(20)},
    }
    for name, (correct, total) in axis.items():
        result[name] = {
            "precision": round(correct / total, 4) if total else 0,
            "wilson": wilson_z(correct, total, z),
            "covered": total,
        }
    return result


def paired_coverage_bootstrap(rows, base_pred, cand_pred, z):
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


def taxonomy_projections():
    """Parse LifeContext/ActivityMode from Kotlin source."""
    text = (ROOT / "app/src/dikciz/kotlin/org/fossify/home"
            / "dikciz/DikcizTaxonomyAxis.kt").read_text(
                encoding="utf-8")
    enum_block = text.split("enum class DikcizAppDomain")[1]
    enum_block = enum_block.split("companion object")[0]
    persisted = dict(re.findall(
        r'(\w+)\("([a-z_]+)"\)', enum_block))
    projections = {}
    for axis_name, function in (
            ("lifeContext", "lifeContextOf"),
            ("activityMode", "activityModeOf")):
        block = text.split(f"private fun {function}")[1]
        block = block.split("private fun")[0]
        table = {}
        for names, bucket in re.findall(
                r'((?:DikcizAppDomain\.\w+,?\s*)+)->\s*"([^"]+)"',
                block):
            for name in re.findall(r"DikcizAppDomain\.(\w+)", names):
                table[persisted[name]] = bucket
        if set(table) != set(DOMAINS):
            raise ValueError(
                f"{axis_name} projection incomplete: "
                f"{sorted(set(DOMAINS) - set(table))}")
        projections[axis_name] = table
    return projections


def join_main_activity(rows, ingested):
    if not ingested:
        return rows
    path = pathlib.Path(ingested) / "appfilter.json"
    if not path.is_file():
        return rows
    appfilter = {}
    for row in json.loads(path.read_text(encoding="utf-8"))["rows"]:
        appfilter[row["packageName"].lower()] = row.get(
            "mainActivity")
    joined = []
    for row in rows:
        copy = dict(row)
        if not copy.get("mainActivity"):
            copy["mainActivity"] = appfilter.get(
                row["packageName"].lower())
        joined.append(copy)
    return joined


def developer_link(row, popular):
    group = developer_group(row["packageName"])
    siblings = [domain for package, domain in popular.items()
                if package != row["packageName"]
                and developer_group(package) == group]
    buckets = {PURPOSE_PROJECTION[domain] for domain in siblings}
    if len(buckets) != 1 or not siblings:
        return None
    return siblings[0]


def _centroid_vector(package, label):
    vector = collections.Counter()
    for token in tokens(label or "") | package_tokens(package):
        vector[token] += 1.0
        padded = "##" + token + "##"
        for index in range(len(padded) - 2):
            vector["g:" + padded[index:index + 3]] += 0.5
    return vector


_CENTROID_CACHE = {}


def _centroid_profiles(popular):
    key = id(popular)
    if key in _CENTROID_CACHE:
        return _CENTROID_CACHE[key]
    by_bucket = collections.defaultdict(list)
    for package, domain in popular.items():
        by_bucket[PURPOSE_PROJECTION[domain]].append(package)
    means = {}
    for bucket, packages in by_bucket.items():
        total = collections.Counter()
        for package in packages:
            for feature, value in _centroid_vector(
                    package, "").items():
                total[feature] += value / len(packages)
        means[bucket] = total
    documents = collections.Counter()
    for mean in means.values():
        for feature in mean:
            documents[feature] += 1
    idf = {feature: math.log((1 + len(means)) / (1 + count)) + 1
           for feature, count in documents.items()}
    profiles = {
        bucket: {f: v * idf.get(f, 1.0)
                 for f, v in mean.items()}
        for bucket, mean in means.items()}
    _CENTROID_CACHE[key] = (profiles, idf)
    return profiles, idf


def centroid_match(row, popular):
    """Popular-table bucket centroids, package words only.

    Mirrors DikcizMemberCentroid thresholds (cosine
    >= 0.25, margin >= 0.08) with TF-IDF over bucket
    profiles. Member labels are unknown offline, so
    profiles use package tokens only: a proxy, recorded
    as such.
    """
    profiles, idf = _centroid_profiles(popular)

    def weighted(vector):
        return {f: v * idf.get(f, 1.0) for f, v in vector.items()}

    def norm(vector):
        return math.sqrt(sum(v * v for v in vector.values()))

    vector = weighted(_centroid_vector(
        row["packageName"], row.get("name")))
    vector_norm = norm(vector)
    if not vector_norm:
        return None
    scored = []
    for bucket, profile in profiles.items():
        profile_norm = norm(profile)
        cosine = sum(vector.get(f, 0.0) * v
                     for f, v in profile.items()) / (
                         vector_norm * profile_norm)
        scored.append((cosine, bucket))
    if not scored:
        return None
    scored.sort(reverse=True)
    if scored[0][0] >= 0.25 and (
            len(scored) == 1
            or scored[0][0] - scored[1][0] >= 0.08):
        # Representative leaf: first domain in the bucket.
        return next(domain for domain in DOMAINS
                    if PURPOSE_PROJECTION[domain] == scored[0][1])
    return None


def phone_tiers(rows, asset, popular, z):
    """Tier predictions in Kotlin classify() order."""
    tiers = {name: [] for name in
             ("T1-popular", "T4-model", "T5-developer",
              "T6-centroid")}
    tier_rows = {name: [] for name in tiers}
    final = []
    for row in rows:
        tier = prediction = None
        if row["packageName"] in popular:
            tier, prediction = "T1-popular", popular[
                row["packageName"]]
        else:
            prediction = predict(asset, row)
            if prediction is not None:
                tier = "T4-model"
            else:
                prediction = developer_link(row, popular)
                if prediction is not None:
                    tier = "T5-developer"
                else:
                    prediction = centroid_match(row, popular)
                    if prediction is not None:
                        tier = "T6-centroid"
        if tier:
            tiers[tier].append(prediction)
            tier_rows[tier].append(row)
        final.append(prediction)
    return {
        "tiers": {
            name: summarise(tier_rows[name], tiers[name], z)
            for name in tiers},
        "final": summarise(rows, final, z),
        "finalPredictions": final,
    }


def ece(rows, predictions, probs):
    bins = [[0, 0.0, 0] for _ in range(10)]
    covered = 0
    for row, predicted, prob in zip(rows, predictions, probs):
        if predicted is None or prob is None:
            continue
        covered += 1
        slot = min(9, int(prob * 10))
        bins[slot][0] += 1
        bins[slot][1] += prob
        bins[slot][2] += (
            PURPOSE_PROJECTION[predicted]
            == PURPOSE_PROJECTION[row["domain"]])
    if not covered:
        return None
    return round(sum(
        slot[0] / covered
        * abs(slot[1] / slot[0] - slot[2] / slot[0])
        for slot in bins if slot[0]), 4)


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
        default=str(ASSETS / "classifier-model-v1.json"))
    parser.add_argument("--base-popular", default=None)
    parser.add_argument(
        "--candidate-popular",
        default=str(ASSETS / "popular-apps-v1.json"))
    parser.add_argument(
        "--ingested-dir",
        default="/home/muse/workspace/dev/dec29-classifier"
        "/ingested")
    parser.add_argument(
        "--ablations",
        default=str(ROOT / ".testing/classifier-dec29"
                    / "ablations.json"))
    parser.add_argument(
        "--out",
        default=str(RESOURCES / "category-locked-eval-v4.json"))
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
    if hashlib.sha256(sealed_text.encode()).hexdigest() \
            != commitment["sealedFileSha256"]:
        print("sealed file SHA-256 does not match commitment",
              file=sys.stderr)
        return 1
    sealed = json.loads(sealed_text)
    rows = sealed["rows"]
    canonical = json.dumps(
        rows, sort_keys=True, separators=(",", ":"),
        ensure_ascii=False).encode("utf-8")
    if hashlib.sha256(canonical).hexdigest() \
            != commitment["sealedRowsSha256"]:
        print("sealed rows SHA-256 does not match commitment",
              file=sys.stderr)
        return 1
    if len(rows) != commitment["nRows"]:
        print("sealed row count does not match commitment",
              file=sys.stderr)
        return 1
    z = args.ci_z
    base = load_asset(args.base_model)
    cand = load_asset(args.candidate_model)
    base_popular = load_popular(
        args.base_popular or args.candidate_popular)
    cand_popular = load_popular(args.candidate_popular)
    projections = taxonomy_projections()
    rows = join_main_activity(rows, args.ingested_dir)
    base_pred = [predict(base, row) for row in rows]
    cand_pred = [predict(cand, row) for row in rows]
    arms = {
        "base": summarise(rows, base_pred, z, projections),
        "candidate": summarise(rows, cand_pred, z, projections),
    }
    consensus = [(row, pred) for row, pred in zip(rows, cand_pred)
                 if row.get("labelTier") != "a-only"]
    arms["candidateConsensusSubset"] = summarise(
        [row for row, _ in consensus],
        [pred for _, pred in consensus], z, projections)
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
    bootstrap = paired_coverage_bootstrap(
        rows, base_pred, cand_pred, z)
    cand_summary, base_summary = arms["candidate"], arms["base"]

    # Phone sets, both arms.
    phone_rows = join_main_activity(json.loads(
        (RESOURCES / "category-phone-sets-v1.json").read_text(
            encoding="utf-8"))["rows"], args.ingested_dir)
    tail_rows = [row for row in phone_rows if row["tail"]]
    phone = {}
    for name, asset, popular in (
            ("base", base, base_popular),
            ("candidate", cand, cand_popular)):
        phone[name] = {
            "unmasked": phone_tiers(phone_rows, asset, popular, z),
            "tail": phone_tiers(tail_rows, asset, popular, z),
        }
        for view in phone[name].values():
            view.pop("finalPredictions", None)
    cand_phone = phone["candidate"]
    base_phone = phone["base"]

    # Historical v2/v3, masked model tier.
    historical = {}
    for name, filename, key in (
            ("v2", "category-eval-v2.json", "heldOut"),
            ("v3", "category-test-v3.json", "rows")):
        fixture = json.loads((RESOURCES / filename).read_text(
            encoding="utf-8"))[key]
        fixture = join_main_activity(fixture, args.ingested_dir)
        for row in fixture:
            row.setdefault("bucket",
                           PURPOSE_PROJECTION[row["domain"]])
            row.setdefault("name", row.get("name") or "")
        historical[name] = {
            arm: summarise(
                fixture,
                [predict(asset, row) for row in fixture], z)
            for arm, asset in (("base", base),
                               ("candidate", cand))}

    # Encryption veto + icon-only.
    pgp = json.loads((RESOURCES
                      / "category-pgp-regression-v1.json")
                     .read_text(encoding="utf-8"))["apps"]
    encryption_finance = 0
    for app in pgp:
        row = {"packageName": app["packageName"],
               "name": app["label"], "permissions": [],
               "descriptionTokens": []}
        predicted = cand_popular.get(app["packageName"]) \
            or predict(cand, row)
        if predicted and PURPOSE_PROJECTION[predicted] == "Finance":
            encryption_finance += 1
    for row, predicted in zip(rows, cand_pred):
        if predicted and matches_encryption(
                row.get("name") or "", row["packageName"]) \
                and PURPOSE_PROJECTION[predicted] == "Finance":
            encryption_finance += 1
    icon_only_triggers = 0
    if cand["iconWeights"] and cand["iconCap"] > 0:
        # Worst-case icon contribution per domain vs margin.
        totals = collections.Counter()
        for weights in cand["iconWeights"].values():
            for domain, weight in weights.items():
                totals[domain] += abs(weight)
        if totals and max(totals.values()) >= cand["margin"]:
            icon_only_triggers = 1

    # ECE: Dev-CV OOF from ablations + locked candidate.
    dev_ece = None
    ablations_path = pathlib.Path(args.ablations)
    if ablations_path.is_file():
        dev_ece = json.loads(ablations_path.read_text(
            encoding="utf-8"))["winners"]["finalMetrics"].get("ece")
    locked_ece = ece(
        rows, cand_pred,
        [top_bucket_prob(cand, row) for row in rows])

    # Monotonicity across phone tiers T1 >= T4 >= T5 >= T6
    # (T2/T3 have no fixture support), 2pp tolerance.
    tier_precision = []
    for tier in ("T1-popular", "T4-model", "T5-developer",
                 "T6-centroid"):
        summary = cand_phone["unmasked"]["tiers"][tier]
        if summary["covered"]:
            tier_precision.append(
                (tier, summary["bucketPrecision"]))
    monotonic = all(
        tier_precision[i][1] + 0.02 >= tier_precision[i + 1][1]
        for i in range(len(tier_precision) - 1))

    worst_bucket = min(
        (part["bucketPrecision"]
         for part in per_bucket.values() if part["covered"] >= 15),
        default=0.0)
    tail_final = cand_phone["tail"]["final"]
    unmasked_final = cand_phone["unmasked"]["final"]
    unmasked_auto = cand_phone["unmasked"]["tiers"]["T1-popular"]
    gates = {
        "G-1-maskedV4aAcceptableWilson>=0.88":
            cand_summary["acceptableWilson"][0] >= 0.88,
        "G-1-maskedV4aStrictWilson>=0.85":
            cand_summary["bucketWilson"][0] >= 0.85,
        "G-1-phoneUnmaskedAutoAcceptableWilson>=0.92":
            unmasked_auto["acceptableWilson"][0] >= 0.92,
        "G-1-phoneUnmaskedAutoStrictWilson>=0.90":
            unmasked_auto["bucketWilson"][0] >= 0.90,
        "G-1-phoneTailAcceptableWilson>=0.88":
            tail_final["acceptableWilson"][0] >= 0.88,
        "G-1-phoneTailStrictWilson>=0.85":
            tail_final["bucketWilson"][0] >= 0.85,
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
        "G-2b-lifeContextWilson>=0.88":
            cand_summary["lifeContext"]["wilson"][0] >= 0.88,
        "G-2b-activityModeWilson>=0.88":
            cand_summary["activityMode"]["wilson"][0] >= 0.88,
        "G-2c-modelTierAcceptableWilson>=0.82":
            cand_summary["acceptableWilson"][0] >= 0.82,
        "G-2c-modelTierStrictWilson>=0.78":
            cand_summary["bucketWilson"][0] >= 0.78,
        "G-2c-developerCentroidNonInferior": all(
            cand_phone["unmasked"]["tiers"][tier]
            ["bucketPrecision"]
            >= base_phone["unmasked"]["tiers"][tier]
            ["bucketPrecision"] - 0.02
            for tier in ("T5-developer", "T6-centroid")
            if cand_phone["unmasked"]["tiers"][tier]["covered"]
            and base_phone["unmasked"]["tiers"][tier]["covered"]),
        "G-3-pairedCoverageDeltaLower>=0.10":
            bootstrap["deltaCoverageLower"] >= 0.10,
        "G-3-phoneTailCoverageWilson>=0.55":
            tail_final["coverageWilson"][0] >= 0.55,
        "G-3-phoneUnmaskedAutoCoverage>=0.60":
            unmasked_auto["covered"] / unmasked_final["n"] >= 0.60,
        "G-3-phoneUnmaskedTotalCoverage>=0.78":
            unmasked_final["coverage"] >= 0.78,
        "G-4-financeCoverage>base":
            per_bucket.get("Finance", {}).get("coverage", 0)
            > finance_base["coverage"],
        "G-4-noBucketZeroCovered": all(
            part["covered"] > 0 for part in per_bucket.values()),
        "G-4-worstBucketPrecision>=0.75": worst_bucket >= 0.75,
        "G-5-encryptionFinanceZero": encryption_finance == 0,
        "G-5-wrongFinance<=base":
            cand_summary["wronglyShownAsFinance"]
            <= base_summary["wronglyShownAsFinance"],
        "G-5-iconOnlyZero": icon_only_triggers == 0,
        "G-6-tierMonotonicity": monotonic,
        "G-6-eceDevCv<=0.08":
            dev_ece is not None and dev_ece <= 0.08,
        "G-6-eceLocked<=0.08":
            locked_ece is not None and locked_ece <= 0.08,
        "G-7-v2Coverage>57":
            historical["v2"]["candidate"]["covered"] > 57,
        "G-7-v3Coverage>106":
            historical["v3"]["candidate"]["covered"] > 106,
        "G-7-v3BucketPrecision>=0.8208":
            historical["v3"]["candidate"]["bucketPrecision"]
            >= 0.8208,
        "G-7-v2BucketNonInferior":
            historical["v2"]["candidate"]["bucketPrecision"]
            >= historical["v2"]["base"]["bucketPrecision"],
    }
    record = {
        "version": 4, "ciZ": z, "regime": REGIME,
        "lockedRows": len(rows),
        "sealedRowsSha256": commitment["sealedRowsSha256"],
        "baseModelSha256": base["sha256"],
        "candidateModelSha256": cand["sha256"],
        "arms": arms, "perBucketCandidate": per_bucket,
        "financeBase": finance_base,
        "pairedCoverageBootstrap": bootstrap,
        "phoneSets": phone,
        "historical": historical,
        "encryptionFinanceCount": encryption_finance,
        "iconOnlyTriggers": icon_only_triggers,
        "ece": {"devCvOof": dev_ece, "locked": locked_ece},
        "tierPrecisionPhone": tier_precision,
        "worstBucketPrecision": worst_bucket,
        "gates": gates,
        "shipNewModel": all(gates.values()),
        "note": "Fixtures carry no manifest roles; G-1/G-2c "
        "tail and masked tiers are the model tier, the "
        "only evidence available offline. Developer/"
        "centroid tiers are popular-table simulations.",
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(record, indent=1, sort_keys=True)
                   + "\n", encoding="utf-8")
    print(json.dumps({"base": base_summary,
                      "candidate": cand_summary,
                      "gates": gates,
                      "shipNewModel": record["shipNewModel"]},
                     indent=1, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
