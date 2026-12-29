#!/usr/bin/env python3
"""Build CL-4 benchmarks: sealed locked v4a, phone sets, Dev-CV.

Label tiers (recorded per locked row):
  consensus  Annotator A (source category/type) and
             Annotator B (rubric keyword) agree on bucket.
  a-only     A labels, B abstains. B disagreement on
             bucket excludes the row entirely.
Consensus-only pooling was measured infeasible for a
balanced benchmark (Shopping 0, Food 5, Social 7 after
alias/popular/v2/v3 exclusions), so a-only rows fill
scarce buckets; gates report the consensus subset
separately. Locked rows are written ONLY to the sealed
out-of-tree path (chmod 400); the repo gets developer
exclusions + a SHA-256 commitment, never locked rows.

Adaptation from plan Stage A N=800 at ~57/bucket:
per-bucket cap 50, one row per developer group, scarce
buckets take their whole eligible pool. Expected
N~614 with unequal buckets; macro reporting applies.
"""
import argparse
import collections
import hashlib
import json
import os
import pathlib
import stat
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from build_real_corpus import (  # noqa: E402
    developer_group, load_alias_corpus,
)
from rubric_annotator import annotate  # noqa: E402
from train_category_classifier import PURPOSE_PROJECTION  # noqa: E402

SEED = "cl4-benchmarks-v4a"
LOCKED_BUCKET_CAP = 50
LOCKED_LOCALIZED_PER_BUCKET = 12
LOCALE_PREFERENCE = (
    "zh-CN", "zh", "zh-hans", "zh-TW", "zh-hant", "ja-JP",
    "ja", "ko-KR", "ko", "ru-RU", "ru", "ar", "hi", "uk",
    "fa", "ur", "bn", "th",
)
PERSONAS = {
    "P1-mainstream": (
        "Communication", "Social", "Media", "Shopping",
        "Food & Dining", "Travel & Transit", "Finance",
        "Productivity", "Photos & Camera", "Games"),
    "P2-foss-privacy": (
        "Security & Privacy", "Utilities & Control",
        "Communication", "Reading & Learning",
        "Productivity", "Media", "Finance", "Social"),
    "P3-multilingual": (
        "Communication", "Social", "Media",
        "Reading & Learning", "Travel & Transit",
        "Shopping", "Food & Dining", "Games", "Finance"),
    "P4-work-finance": (
        "Productivity", "Finance", "Security & Privacy",
        "Communication", "Travel & Transit",
        "Utilities & Control", "Reading & Learning"),
    "P5-creator-gamer": (
        "Games", "Media", "Photos & Camera", "Social",
        "Communication", "Productivity", "Shopping",
        "Health & Fitness"),
}
PHONE_PER_PERSONA = 140
PHONE_TAIL_PER_PERSONA = 60
DEV_CV_TARGET = 2200
DEV_CV_BUCKET_CAPS = {"Games": 350, "Utilities & Control": 300}


def _hash(text):
    return hashlib.sha256(f"{SEED}:{text}".encode()).hexdigest()


def _canonical(rows):
    return json.dumps(rows, sort_keys=True,
                      separators=(",", ":"),
                      ensure_ascii=False).encode("utf-8")


def load_exclusions():
    alias = load_alias_corpus()
    popular = json.loads((
        ROOT / "app/src/dikciz/assets/categories"
        / "popular-apps-v1.json").read_text(encoding="utf-8"))
    excluded = {row["packageName"].lower() for row in alias}
    excluded |= {package.lower() for package in popular["apps"]}
    for name, key in [("category-eval-v2.json", "heldOut"),
                      ("category-test-v3.json", "rows")]:
        data = json.loads((
            ROOT / "app/src/testDikcizDebug/resources" / name
        ).read_text(encoding="utf-8"))
        excluded |= {row["packageName"].lower()
                     for row in data[key]}
    return alias, set(popular["apps"]), excluded


def load_pool(ingested, excluded, alias_devs):
    """A-labeled rows, B-disagreement excluded, deduped."""
    appfilter = {}
    appfilter_path = ingested / "appfilter.json"
    if appfilter_path.is_file():
        for row in json.loads(appfilter_path.read_text(
                encoding="utf-8"))["rows"]:
            appfilter[row["packageName"].lower()] = row
    pool = {}
    for filename, source in [("fdroid.json", "S1-fdroid"),
                             ("wikidata.json", "S2-wikidata")]:
        rows = json.loads(
            (ingested / filename).read_text(encoding="utf-8"))["rows"]
        for row in rows:
            package = row["packageName"]
            key = package.lower()
            if (not row["domain"] or not row["name"]
                    or key in excluded or key in pool
                    or developer_group(package) in alias_devs):
                continue
            domain_b = annotate(package, row["name"])
            bucket = PURPOSE_PROJECTION[row["domain"]]
            if domain_b and PURPOSE_PROJECTION[domain_b] != bucket:
                continue  # B disagrees: exclude, never force
            if domain_b and domain_b == row["domain"]:
                tier = "consensus"
            elif domain_b:
                tier = "consensus-bucket"
            else:
                tier = "a-only"
            localized = row.get("localizedNames") or {}
            label_locale = next(
                (locale for locale in LOCALE_PREFERENCE
                 if localized.get(locale)), None)
            icon = appfilter.get(key, {})
            pool[key] = {
                "packageName": package,
                "name": row["name"],
                "nameEn": row["name"],
                "localizedName": (
                    localized.get(label_locale)
                    if label_locale else None),
                "labelLocale": label_locale,
                "domain": row["domain"],
                "bucket": bucket,
                "acceptableDomains": (
                    [domain_b] if tier == "consensus-bucket"
                    else []),
                "labelTier": tier,
                "source": source,
                "permissions": row.get("permissions", []),
                "descriptionTokens": row.get(
                    "descriptionTokens", []),
                "sitelinks": row.get("sitelinks", 0),
                "mainActivity": icon.get("mainActivity"),
                "developerGroup": developer_group(package),
            }
    return list(pool.values())


def select_locked(pool):
    by_bucket = collections.defaultdict(list)
    for row in pool:
        by_bucket[row["bucket"]].append(row)
    tier_rank = {"consensus": 0, "consensus-bucket": 1,
                 "a-only": 2}
    selected = []
    global_used_devs = set()
    for bucket in sorted(by_bucket):
        ordered = sorted(
            by_bucket[bucket],
            key=lambda row: (tier_rank[row["labelTier"]],
                             _hash("locked:" + row["packageName"])))
        chosen, used_devs = [], global_used_devs

        def take(candidates, limit):
            for row in candidates:
                if len(chosen) >= limit:
                    return
                if row["developerGroup"] in used_devs:
                    continue
                chosen.append(row)
                used_devs.add(row["developerGroup"])

        localized = [row for row in ordered
                     if row["localizedName"]]
        take(localized, LOCKED_LOCALIZED_PER_BUCKET)
        for row in chosen:
            row = dict(row)
            row["name"] = row["localizedName"]
            selected.append(row)
        before = len(chosen)
        take(ordered, LOCKED_BUCKET_CAP)
        selected.extend(dict(row) for row in chosen[before:])
    selected.sort(key=lambda row: (row["bucket"],
                                   row["packageName"]))
    return selected


def select_phone(alias, pool, locked_devs, popular):
    display = json.loads((
        ROOT / "scripts/category_classifier"
        / "alias-display-names-v1.json").read_text(
            encoding="utf-8"))["names"]
    mainstream = []
    for row in alias:
        mainstream.append({
            "packageName": row["packageName"],
            "name": display[row["packageName"]]["name"],
            "domain": row["domain"],
            "bucket": PURPOSE_PROJECTION[row["domain"]],
            "permissions": [],
            "descriptionTokens": row["aliasTerms"],
            "inPopular": row["packageName"] in popular,
            "tail": False,
        })
    tail_pool = [row for row in pool
                 if row["developerGroup"] not in locked_devs]
    used_main, used_tail, phone = set(), set(), []
    for persona, buckets in PERSONAS.items():
        main_candidates = sorted(
            (row for row in mainstream
             if row["bucket"] in buckets
             and row["packageName"] not in used_main),
            key=lambda row: _hash(
                f"phone:{persona}:{row['packageName']}"))
        main_take = main_candidates[
            :PHONE_PER_PERSONA - PHONE_TAIL_PER_PERSONA]
        tail_candidates = sorted(
            (row for row in tail_pool
             if row["bucket"] in buckets
             and row["packageName"] not in used_tail),
            key=lambda row: _hash(
                f"phone-tail:{persona}:{row['packageName']}"))
        tail_take = tail_candidates[:PHONE_TAIL_PER_PERSONA]
        if len(main_take) + len(tail_take) < PHONE_PER_PERSONA:
            # Fill from any bucket, tail first to keep the
            # >=40% out-of-table guarantee.
            extra_tail = sorted(
                (row for row in tail_pool
                 if row["packageName"] not in used_tail
                 and row not in tail_take),
                key=lambda row: _hash(
                    f"phone-fill:{persona}:{row['packageName']}"))
            need = PHONE_PER_PERSONA - len(main_take) - len(tail_take)
            tail_take.extend(extra_tail[:need])
        for row in main_take:
            used_main.add(row["packageName"])
            phone.append({**row, "persona": persona})
        for row in tail_take:
            used_tail.add(row["packageName"])
            phone.append({
                "packageName": row["packageName"],
                "name": row["nameEn"],
                "domain": row["domain"],
                "bucket": row["bucket"],
                "permissions": row["permissions"],
                "descriptionTokens": row["descriptionTokens"],
                "inPopular": False,
                "tail": True,
                "persona": persona,
            })
    return phone, used_tail


def select_dev_cv(alias, pool, locked_devs, phone_tail):
    display = json.loads((
        ROOT / "scripts/category_classifier"
        / "alias-display-names-v1.json").read_text(
            encoding="utf-8"))["names"]
    rows = []
    for row in alias:
        rows.append({
            "packageName": row["packageName"],
            "name": display[row["packageName"]]["name"],
            "domain": row["domain"],
            "bucket": PURPOSE_PROJECTION[row["domain"]],
            "source": "S0-aliases",
            "permissions": [],
            "descriptionTokens": row["aliasTerms"],
            "developerGroup": developer_group(row["packageName"]),
        })
    candidates = [row for row in pool
                  if row["developerGroup"] not in locked_devs
                  and row["packageName"] not in phone_tail]
    by_bucket = collections.defaultdict(list)
    for row in candidates:
        by_bucket[row["bucket"]].append(row)
    for bucket in by_bucket:
        by_bucket[bucket].sort(
            key=lambda row: _hash("devcv:" + row["packageName"]))
    need = DEV_CV_TARGET - len(rows)
    taken = collections.Counter()
    # Round-robin across buckets for balance, respecting caps.
    while need > 0:
        progressed = False
        for bucket in sorted(by_bucket):
            if need <= 0:
                break
            cap = DEV_CV_BUCKET_CAPS.get(bucket, DEV_CV_TARGET)
            if taken[bucket] >= cap or not by_bucket[bucket]:
                continue
            row = by_bucket[bucket].pop(0)
            taken[bucket] += 1
            need -= 1
            progressed = True
            rows.append({
                "packageName": row["packageName"],
                "name": row["nameEn"],
                "domain": row["domain"],
                "bucket": row["bucket"],
                "source": row["source"],
                "permissions": row["permissions"],
                "descriptionTokens": row["descriptionTokens"],
                "developerGroup": row["developerGroup"],
            })
        if not progressed:
            break
    for row in rows:
        row["fold"] = int(hashlib.sha256(
            f"{SEED}:fold:{row['developerGroup']}".encode()
        ).hexdigest(), 16) % 5
    rows.sort(key=lambda row: (row["fold"], row["packageName"]))
    return rows


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ingested-dir", required=True)
    parser.add_argument(
        "--sealed-path", required=True,
        help="out-of-tree sealed locked rows path")
    args = parser.parse_args(argv)
    ingested = pathlib.Path(args.ingested_dir).resolve()
    sealed = pathlib.Path(args.sealed_path).resolve()
    if sealed == ROOT or ROOT in sealed.parents:
        print("refusing sealed path inside the git repo",
              file=sys.stderr)
        return 2
    alias, popular, excluded = load_exclusions()
    alias_devs = {developer_group(row["packageName"])
                  for row in alias}
    pool = load_pool(ingested, excluded, alias_devs)
    # Dev-CV is a tuning set, not a locked set: popular
    # F-Droid rows are legitimate training-distribution
    # rows there (still no alias/v2/v3, no locked devs).
    dev_excluded = {row["packageName"].lower() for row in alias}
    for name, key in [("category-eval-v2.json", "heldOut"),
                      ("category-test-v3.json", "rows")]:
        data = json.loads((
            ROOT / "app/src/testDikcizDebug/resources" / name
        ).read_text(encoding="utf-8"))
        dev_excluded |= {row["packageName"].lower()
                         for row in data[key]}
    dev_pool = load_pool(ingested, dev_excluded, alias_devs)
    locked = select_locked(pool)
    locked_devs = {row["developerGroup"] for row in locked}
    phone, phone_tail = select_phone(
        alias, pool, locked_devs, popular)
    dev_cv = select_dev_cv(alias, dev_pool, locked_devs, phone_tail)
    # Sealed locked rows (out-of-tree only).
    sealed.parent.mkdir(parents=True, exist_ok=True)
    if sealed.exists():
        os.chmod(sealed, stat.S_IRUSR | stat.S_IWUSR)
    sealed_payload = {
        "version": 4, "stage": "A", "seed": SEED,
        "rows": locked,
        "rowsSha256": hashlib.sha256(
            _canonical(locked)).hexdigest(),
    }
    sealed_text = json.dumps(
        sealed_payload, indent=1, sort_keys=True,
        ensure_ascii=False) + "\n"
    sealed.write_text(sealed_text, encoding="utf-8")
    os.chmod(sealed, stat.S_IRUSR)
    bucket_counts = dict(sorted(collections.Counter(
        row["bucket"] for row in locked).items()))
    commitment = {
        "version": 4,
        "stage": "A",
        "seed": SEED,
        "createdDate": "2026-12-29",
        "nRows": len(locked),
        "bucketCounts": bucket_counts,
        "labelTiers": dict(sorted(collections.Counter(
            row["labelTier"] for row in locked).items())),
        "nonLatinRows": sum(
            1 for row in locked if row["name"] != row["nameEn"]),
        "acceptableSecondaryRows": sum(
            1 for row in locked if row["acceptableDomains"]),
        "sealedRowsSha256": sealed_payload["rowsSha256"],
        "sealedFileSha256": hashlib.sha256(
            sealed_text.encode("utf-8")).hexdigest(),
        "adaptation": (
            "Plan Stage A N=800 at ~57/bucket was measured "
            "infeasible with lawful dual-source labels "
            "(consensus-only Shopping 0, Food 5 after "
            "exclusions). Cap 50/bucket, one row per "
            "developer, scarce buckets take their whole "
            "eligible pool; a-only tier fills scarce "
            "buckets, B-disagreement excluded. Macro "
            "reporting; per-bucket CIs diagnostic."),
        "attemptCap": {
            "maxLockedAttempts": 2,
            "primaryCiZ": 1.96,
            "contingencyCiZ": 2.2414,
        },
    }
    scripts_dir = ROOT / "scripts/category_classifier"
    (scripts_dir / "locked-v4-commitment.json").write_text(
        json.dumps(commitment, indent=1, sort_keys=True) + "\n",
        encoding="utf-8")
    (scripts_dir / "locked-developers-v4.json").write_text(
        json.dumps({
            "version": 4,
            "note": "Developer groups of sealed v4a locked "
                    "rows; rows themselves stay out-of-tree.",
            "developers": sorted(locked_devs),
        }, indent=1, sort_keys=True) + "\n", encoding="utf-8")
    resources = ROOT / "app/src/testDikcizDebug/resources"
    (resources / "category-phone-sets-v1.json").write_text(
        json.dumps({"version": 1, "seed": SEED, "rows": phone},
                   separators=(",", ":"), sort_keys=True,
                   ensure_ascii=False) + "\n", encoding="utf-8")
    (resources / "category-dev-cv-v1.json").write_text(
        json.dumps({"version": 1, "seed": SEED, "rows": dev_cv},
                   separators=(",", ":"), sort_keys=True,
                   ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"locked v4a sealed: {len(locked)} rows, "
          f"buckets {bucket_counts}, tiers "
          f"{commitment['labelTiers']}, nonLatin "
          f"{commitment['nonLatinRows']}, acceptable "
          f"{commitment['acceptableSecondaryRows']}")
    print(f"phone sets: {len(phone)} rows, tail "
          f"{sum(1 for r in phone if r['tail'])}")
    print(f"dev-cv: {len(dev_cv)} rows, folds "
          f"{dict(sorted(collections.Counter(r['fold'] for r in dev_cv).items()))}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
