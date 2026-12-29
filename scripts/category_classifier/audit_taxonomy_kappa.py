#!/usr/bin/env python3
"""CL-3 taxonomy rubric-consistency audit.

Stratified N=200 sample from the Annotator-A labeled
pool (S1 F-Droid category mapping + S2 Wikidata type
mapping, ingested out-of-tree), excluding alias,
popular-apps, and v2/v3 packages. Annotator B is the
rubric keyword annotator (name+package only). Reports
Cohen kappa at bucket and leaf level on B-labeled rows,
B coverage, acceptable-set agreement, and boundary
confusion pairs. This measures source-vs-rubric
consistency, not human inter-annotator agreement.
"""
import argparse
import collections
import hashlib
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from build_real_corpus import load_alias_corpus  # noqa: E402
from rubric_annotator import annotate  # noqa: E402
from train_category_classifier import PURPOSE_PROJECTION  # noqa: E402

SEED = "cl3-taxonomy-audit-v1"
# Bucket pairs a reasonable user could file either way
# (rubric boundary rules); symmetric.
ACCEPTABLE_BUCKET_PAIRS = {
    frozenset(pair) for pair in [
        ("Communication", "Social"),
        ("Productivity", "Reading & Learning"),
        ("Productivity", "Utilities & Control"),
        ("Reading & Learning", "Social"),
        ("Media", "Reading & Learning"),
        ("Photos & Camera", "Media"),
        ("Finance", "Shopping"),
        ("Shopping", "Food & Dining"),
        ("Travel & Transit", "Utilities & Control"),
        ("Health & Fitness", "Utilities & Control"),
        ("Security & Privacy", "Utilities & Control"),
        ("Security & Privacy", "Finance"),
        ("Games", "Social"),
        ("Games", "Media"),
    ]
}


def kappa(pairs):
    n = len(pairs)
    if not n:
        return None, None
    observed = sum(1 for a, b in pairs if a == b) / n
    count_a = collections.Counter(a for a, _ in pairs)
    count_b = collections.Counter(b for _, b in pairs)
    expected = sum(
        count_a[key] / n * count_b[key] / n
        for key in set(count_a) | set(count_b))
    if expected >= 1.0:
        return observed, 1.0
    return observed, (observed - expected) / (1.0 - expected)


def load_pool(ingested):
    excluded = {row["packageName"].lower()
                for row in load_alias_corpus()}
    popular = json.loads((
        ROOT / "app/src/dikciz/assets/categories"
        / "popular-apps-v1.json").read_text(encoding="utf-8"))
    excluded |= {package.lower() for package in popular["apps"]}
    for name, key in [("category-eval-v2.json", "heldOut"),
                      ("category-test-v3.json", "rows")]:
        data = json.loads((
            ROOT / "app/src/testDikcizDebug/resources" / name
        ).read_text(encoding="utf-8"))
        excluded |= {row["packageName"].lower()
                     for row in data[key]}
    pool = []
    seen = set()
    for filename, source in [("fdroid.json", "S1-fdroid"),
                             ("wikidata.json", "S2-wikidata")]:
        rows = json.loads(
            (ingested / filename).read_text(encoding="utf-8"))["rows"]
        for row in rows:
            package = row["packageName"]
            if (not row["domain"] or not row["name"]
                    or package.lower() in excluded
                    or package.lower() in seen):
                continue
            seen.add(package.lower())
            pool.append({
                "packageName": package, "name": row["name"],
                "domainA": row["domain"], "source": source,
            })
    return pool


def stratified_sample(pool, total=200):
    by_bucket = collections.defaultdict(list)
    for row in pool:
        by_bucket[PURPOSE_PROJECTION[row["domainA"]]].append(row)
    buckets = sorted(by_bucket)
    quota = {bucket: total // len(buckets) for bucket in buckets}
    for bucket in buckets[:total % len(buckets)]:
        quota[bucket] += 1
    sample = []
    shortfall = 0
    for bucket in buckets:
        ordered = sorted(
            by_bucket[bucket],
            key=lambda row: hashlib.sha256(
                f"{SEED}:{row['packageName']}".encode()
            ).hexdigest())
        take = ordered[:quota[bucket]]
        shortfall += quota[bucket] - len(take)
        sample.extend(take)
    if shortfall:
        chosen = {row["packageName"] for row in sample}
        rest = sorted(
            (row for row in pool
             if row["packageName"] not in chosen),
            key=lambda row: hashlib.sha256(
                f"{SEED}:fill:{row['packageName']}".encode()
            ).hexdigest())
        sample.extend(rest[:shortfall])
    return sample, {bucket: len(rows)
                    for bucket, rows in sorted(by_bucket.items())}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ingested-dir", required=True)
    parser.add_argument("--out", required=True)
    parser.add_argument("--sample-size", type=int, default=200)
    args = parser.parse_args(argv)
    ingested = pathlib.Path(args.ingested_dir).resolve()
    pool = load_pool(ingested)
    sample, pool_by_bucket = stratified_sample(
        pool, args.sample_size)
    rows = []
    for row in sample:
        domain_b = annotate(row["packageName"], row["name"])
        rows.append({**row, "domainB": domain_b,
                     "bucketA": PURPOSE_PROJECTION[row["domainA"]],
                     "bucketB": (PURPOSE_PROJECTION[domain_b]
                                 if domain_b else None)})
    labeled = [row for row in rows if row["domainB"]]
    bucket_observed, bucket_kappa = kappa(
        [(row["bucketA"], row["bucketB"]) for row in labeled])
    leaf_observed, leaf_kappa = kappa(
        [(row["domainA"], row["domainB"]) for row in labeled])
    acceptable = sum(
        1 for row in labeled
        if row["bucketA"] == row["bucketB"]
        or frozenset((row["bucketA"], row["bucketB"]))
        in ACCEPTABLE_BUCKET_PAIRS)
    confusion = collections.Counter(
        (row["bucketA"], row["bucketB"]) for row in labeled
        if row["bucketA"] != row["bucketB"])
    report = {
        "version": 1,
        "kind": "source-vs-rubric consistency (not human "
                "inter-annotator agreement)",
        "seed": SEED,
        "poolSize": len(pool),
        "poolByBucket": pool_by_bucket,
        "sampleSize": len(rows),
        "sampleByBucket": dict(sorted(collections.Counter(
            row["bucketA"] for row in rows).items())),
        "annotatorBCoverage": len(labeled),
        "annotatorBCoverageRate": (
            len(labeled) / len(rows) if rows else 0.0),
        "bucketObservedAgreement": bucket_observed,
        "bucketKappa": bucket_kappa,
        "leafObservedAgreement": leaf_observed,
        "leafKappa": leaf_kappa,
        "acceptableBucketAgreement": (
            acceptable / len(labeled) if labeled else None),
        "floors": {"bucketKappa": 0.82, "leafKappa": 0.75,
                   "acceptableBucketAgreement": 0.93},
        "floorsMet": {
            "bucketKappa": bool(bucket_kappa is not None
                                and bucket_kappa >= 0.82),
            "leafKappa": bool(leaf_kappa is not None
                              and leaf_kappa >= 0.75),
            "acceptableBucketAgreement": bool(
                labeled and acceptable / len(labeled) >= 0.93),
        },
        "topBucketConfusion": [
            {"bucketA": a, "bucketB": b, "count": count}
            for (a, b), count in confusion.most_common(15)],
        "rows": rows,
    }
    out = pathlib.Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, indent=1, sort_keys=True,
                              ensure_ascii=False) + "\n",
                   encoding="utf-8")
    print(f"audit: sample {len(rows)}, B coverage "
          f"{len(labeled)} ({report['annotatorBCoverageRate']:.1%}), "
          f"bucket kappa {bucket_kappa:.3f}, "
          f"leaf kappa {leaf_kappa:.3f}, acceptable "
          f"{report['acceptableBucketAgreement']:.3f}, "
          f"floors {report['floorsMet']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
