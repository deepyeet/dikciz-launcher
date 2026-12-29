#!/usr/bin/env python3
"""Freeze the D29-15 locked category test set (v3).

Selection is label-only: eligible F-Droid rows (fine
category maps to one domain, Wallet/Security only via
the per-package audit in build_real_corpus.py) whose
developer group appears nowhere in the shipped popular
table (which covers the alias/training corpus and the
old 254-row held-out set). One row per developer group.
Finance and Security buckets are allocated 80 rows
each; the rest is spread across domains. No model is
run on these rows during selection; ambiguous rows
found in the printed Finance/Security audit list are
dropped through DROP_AUDIT and refilled by hash order.

Writes category-test-v3.json (rows + canonical rows
hash) and locked-developers-v3.json (developer groups
only, so training can exclude them without ever
reading the test rows). Commit both before training.
"""
import collections
import hashlib
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from build_real_corpus import (  # noqa: E402
    DOMAINS, ROOT, developer_group, load_alias_corpus,
    load_fdroid_corpus,
)
from train_category_classifier import (  # noqa: E402
    PURPOSE_PROJECTION, tokens,
)

SEED = "dec29-locked-v3"
ALLOCATIONS = {
    "banking": 44, "payments_wallet": 5,
    "investing_crypto": 31,
    "password_auth": 44, "vpn_adblock": 36,
    "device_tools": 24, "files_dev_admin": 20,
    "games_casual_puzzle": 20, "notes_tasks": 20,
    "maps_navigation": 20, "games_action_rpg": 16,
    "medical_wellness": 16, "photo_gallery_edit": 16,
    "social_feeds": 16, "calendar": 14, "messaging": 14,
    "radio_audio_rec": 12, "translation_reference": 12,
    "smart_home_hardware": 12, "books_comics": 12,
    "news": 12, "camera": 12, "fitness_sports": 10,
    "learning_education": 10, "general_assistant": 10,
    "cloud_storage": 10, "email": 9, "browser": 5,
    "podcasts": 4, "retail_marketplace": 4,
    "groceries_deals": 1,
}
# Rows dropped after reading the Finance/Security audit
# list (label audit only, no model output seen).
DROP_AUDIT = {
    # SMS app with a finance dashboard: messaging first.
    "app.clearsms",
    # Vehicle maintenance, lent-items inventory.
    "com.vtrack", "de.freewarepoint.whohasmystuff",
    # Shopping price history, seed bank, food scale.
    "com.ebaschiera.triplecamel", "org.comunes.tane",
    "tmendes.com.analyticalbalancedroid",
    # Course check-in, ticket scanning for organisers.
    "de.bixilon.unithen", "eu.pretix.pretixscan.droid",
    # Hotspot tethering, DNS updater, server manager.
    "be.mygod.vpnhotspot_foss",
    "fr.guillaumevillena.opendnsupdater",
    "org.sirekanyan.outline",
    # Supermarket offers, medical costs, app deals.
    "com.mablanco.pricegrab",
    "io.librehealth.toolkit.cost_of_care",
    "me.sujanpoudel.playdeals",
}

POPULAR = ROOT / "app/src/dikciz/assets/categories/popular-apps-v1.json"
OUT = ROOT / "app/src/testDikcizDebug/resources/category-test-v3.json"
DEVS_OUT = pathlib.Path(__file__).resolve().parent / "locked-developers-v3.json"


def select(index_path):
    alias = load_alias_corpus()
    alias_packages = {r["packageName"].lower() for r in alias}
    popular = json.loads(POPULAR.read_text())["apps"]
    popular_devs = {developer_group(p) for p in popular}
    rows, provenance = load_fdroid_corpus(
        index_path, alias_packages, cap=1000000)
    pool = collections.defaultdict(list)
    for row in rows:
        if developer_group(row["packageName"]) in popular_devs:
            continue
        if row["packageName"] in popular:
            continue
        if row["packageName"] in DROP_AUDIT:
            continue
        pool[row["domain"]].append(row)
    selected = []
    used_devs = set()
    for domain in DOMAINS:
        want = ALLOCATIONS.get(domain, 0)
        if not want:
            continue
        candidates = sorted(
            pool.get(domain, []),
            key=lambda r: hashlib.sha256(
                (SEED + ":" + r["packageName"]).encode()
            ).hexdigest(),
        )
        taken = 0
        for row in candidates:
            if taken >= want:
                break
            dev = developer_group(row["packageName"])
            if dev in used_devs:
                continue
            used_devs.add(dev)
            selected.append(row)
            taken += 1
        if taken < want:
            print(f"WARN {domain}: took {taken}/{want}",
                  file=sys.stderr)
    return selected, provenance


def main():
    if len(sys.argv) < 2:
        print("usage: build_locked_test.py <index> [--audit]",
              file=sys.stderr)
        return 2
    selected, provenance = select(sys.argv[1])
    buckets = collections.Counter(
        PURPOSE_PROJECTION[r["domain"]] for r in selected)
    print(f"selected {len(selected)} buckets {dict(buckets)}")
    if "--audit" in sys.argv:
        for row in sorted(selected, key=lambda r: (r["domain"], r["packageName"])):
            if PURPOSE_PROJECTION[row["domain"]] in (
                    "Finance", "Security & Privacy"):
                print(row["domain"], "|", row["packageName"],
                      "|", row["name"], "|", row["summary"],
                      "|", row["fdroidCategories"])
        return 0
    rows = [{
        "packageName": r["packageName"],
        "domain": r["domain"],
        "bucket": PURPOSE_PROJECTION[r["domain"]],
        "source": "fdroid",
        "name": r["name"],
        "descriptionTokens": sorted(tokens(r["summary"])),
        "permissions": r["permissions"],
        "fdroidCategories": r["fdroidCategories"],
        "labelSource": r["labelSource"],
    } for r in sorted(selected, key=lambda r: r["packageName"])]
    canonical = json.dumps(rows, sort_keys=True,
                           separators=(",", ":"),
                           ensure_ascii=False).encode()
    data = {
        "version": 3,
        "note": (
            "D29-15 locked test set, frozen before any "
            "retraining. Real F-Droid rows only; developer "
            "groups appear nowhere in training, the popular "
            "table, or the old 254-row held-out set. Wallet "
            "split and broad Security resolved per package "
            "by audit; undecidable rows dropped. "
            "descriptionTokens are distilled tokens, not "
            "raw prose. Evaluate once; a second run after "
            "changing the model needs a new test set."
        ),
        "source": {
            "url": "https://f-droid.org/repo/index-v2.json",
            "sha256": provenance["indexSha256"],
            "bytes": provenance["indexBytes"],
            "fetchedDate": "2026-12-29",
        },
        "domains": DOMAINS,
        "allocations": ALLOCATIONS,
        "counts": {
            "rows": len(rows),
            "byBucket": dict(sorted(buckets.items())),
            "byDomain": dict(sorted(collections.Counter(
                r["domain"] for r in rows).items())),
        },
        "rowsSha256": hashlib.sha256(canonical).hexdigest(),
        "rows": rows,
    }
    OUT.write_bytes(json.dumps(
        data, indent=1, sort_keys=True,
        ensure_ascii=False).encode() + b"\n")
    devs = sorted({developer_group(r["packageName"]) for r in rows})
    DEVS_OUT.write_bytes(json.dumps(
        {"version": 3, "seed": SEED,
         "note": "Developer groups of category-test-v3; "
                 "training/popular must exclude these "
                 "without reading the test rows.",
         "developers": devs},
        indent=1, sort_keys=True).encode() + b"\n")
    print("rowsSha256", data["rowsSha256"], "devs", len(devs))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
