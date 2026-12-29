#!/usr/bin/env python3
"""Offline ingest of approved S1-S5 sources (CL-2).

Reads cached snapshots from --sources-dir, writes
deterministic distilled rows to --out-dir. This script
never fetches: no network imports, no subprocess. Raw
description prose is reduced to tokens in memory and
never written; UAD descriptions are dropped entirely.
Output must live outside the git repo (sealed/derived
rows are not committed), so an --out-dir inside the
repo is refused.

Sources (PROVENANCE.md S1-S5 only):
  S1 s1-fdroid-index-v2.json       F-Droid index-v2
  S2 s2-wikidata-packages.json     SPARQL P3418/P3597
     s2-wikidata-labels.json       SPARQL rdfs:label
     s2-wikidata-types.json        SPARQL P31/P366/P136
  S3 s3-lawnicons-appfilter.xml    Apache-2.0, pinned
  S4 s4-arcticons-appfilter.xml    GPL-3.0 XML, pinned
  S5 s5-uadng-uad_lists.json       GPL-3.0, pinned
"""
import argparse
import collections
import hashlib
import json
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from build_real_corpus import (  # noqa: E402
    INFORMATIVE_PERMISSIONS, PACKAGE_RE, fdroid_domain,
)
from train_category_classifier import (  # noqa: E402
    PURPOSE_PROJECTION, tokens,
)
from wikidata_qid_map import domain_for_type_labels  # noqa: E402

SOURCE_FILES = {
    "S1-fdroid": "s1-fdroid-index-v2.json",
    "S2-wikidata-packages": "s2-wikidata-packages.json",
    "S2-wikidata-labels": "s2-wikidata-labels.json",
    "S2-wikidata-types": "s2-wikidata-types.json",
    "S3-lawnicons": "s3-lawnicons-appfilter.xml",
    "S4-arcticons": "s4-arcticons-appfilter.xml",
    "S5-uadng": "s5-uadng-uad_lists.json",
}
# Pins from alias-provenance-ids-v1.json (S3/S4/S5 are
# commit-pinned upstream; S1/S2 are timestamped
# snapshots recorded by hash in the manifest).
PINNED_SHA256 = {
    "S3-lawnicons":
        "159204504f3360d51b5cb94fc276b5c6cf73c2dccac77903731c7fd96e77241b",
    "S4-arcticons":
        "dec901181f513b1e3f8225ebb97bb123d8d29d15e4580afcaf1ba56de0316dbc",
    "S5-uadng":
        "bf4afd3107a6fe3c8dcce4835b563dcc9a7257b962cb0c9a8b75aad1749a3015",
}
LICENSES = {
    "S1-fdroid": "fdroiddata AGPL-3.0 metadata; factual "
                 "IDs/tags + distilled tokens only",
    "S2-wikidata-packages": "CC0 1.0",
    "S2-wikidata-labels": "CC0 1.0",
    "S2-wikidata-types": "CC0 1.0",
    "S3-lawnicons": "Apache-2.0",
    "S4-arcticons": "GPL-3.0 (XML only; no CC-BY-SA icons)",
    "S5-uadng": "GPL-3.0",
}
NON_LATIN_LOCALES = (
    "zh-CN", "zh-TW", "ja-JP", "ko-KR", "ru-RU", "ar",
    "hi", "uk", "fa", "ur", "bn", "th", "el", "he",
)


def _sha256(raw):
    return hashlib.sha256(raw).hexdigest()


def _write(out_dir, name, payload):
    text = json.dumps(payload, indent=1, sort_keys=True,
                      ensure_ascii=False) + "\n"
    (out_dir / name).write_text(text, encoding="utf-8")
    return _sha256(text.encode("utf-8"))


def ingest_fdroid(raw):
    index = json.loads(raw)
    rows = []
    for package in sorted(index["packages"]):
        if not PACKAGE_RE.match(package):
            continue
        entry = index["packages"][package]
        metadata = entry.get("metadata", {})
        names = metadata.get("name") or {}
        name = names.get("en-US")
        summary = (metadata.get("summary") or {}).get("en-US")
        categories = metadata.get("categories", [])
        permissions = []
        versions = entry.get("versions", {})
        if versions:
            latest = max(
                versions.values(),
                key=lambda version: version.get("added", 0))
            for permission in latest.get("manifest", {}).get(
                    "usesPermission", []):
                short = permission.get("name", "").rsplit(".", 1)[-1]
                if short in INFORMATIVE_PERMISSIONS:
                    permissions.append(short)
        rows.append({
            "packageName": package,
            "name": name,
            "localizedNames": {
                locale: names[locale]
                for locale in NON_LATIN_LOCALES
                if names.get(locale)
            },
            "categories": categories,
            "domain": (
                fdroid_domain(package, categories, name, summary)
                if name and summary else None),
            "permissions": sorted(set(permissions)),
            "descriptionTokens": (
                sorted(tokens(summary)) if summary else []),
            "license": metadata.get("license"),
        })
    return rows


def ingest_wikidata(packages_raw, labels_raw, types_raw):
    labels = collections.defaultdict(dict)
    for binding in json.loads(labels_raw)["results"]["bindings"]:
        qid = binding["item"]["value"].rsplit("/", 1)[-1]
        labels[qid][binding["lang"]["value"]] = \
            binding["label"]["value"]
    types = collections.defaultdict(set)
    for binding in json.loads(types_raw)["results"]["bindings"]:
        qid = binding["item"]["value"].rsplit("/", 1)[-1]
        label = binding.get("valueLabel", {}).get("value")
        if label:
            types[qid].add(label)
    by_qid = {}
    for binding in json.loads(packages_raw)["results"]["bindings"]:
        qid = binding["item"]["value"].rsplit("/", 1)[-1]
        row = by_qid.setdefault(qid, {
            "qid": qid, "packagePlay": None,
            "packageFdroid": None, "sitelinks": 0,
        })
        if "pkgPlay" in binding:
            row["packagePlay"] = binding["pkgPlay"]["value"]
        if "pkgFdroid" in binding:
            row["packageFdroid"] = binding["pkgFdroid"]["value"]
        if "sitelinks" in binding:
            row["sitelinks"] = int(binding["sitelinks"]["value"])
    rows = []
    for qid in sorted(by_qid):
        row = by_qid[qid]
        package = row["packagePlay"] or row["packageFdroid"]
        if not package or not PACKAGE_RE.match(package):
            continue
        localized = labels.get(qid, {})
        type_labels = sorted(types.get(qid, ()))
        rows.append({
            "qid": qid,
            "packageName": package,
            "packagePlay": row["packagePlay"],
            "packageFdroid": row["packageFdroid"],
            "name": localized.get("en"),
            "localizedNames": {
                lang: localized[lang]
                for lang in ("zh", "zh-hans", "zh-hant", "ja",
                             "ko", "ru", "ar", "hi", "uk",
                             "fa", "ur", "bn", "th")
                if localized.get(lang)
            },
            "sitelinks": row["sitelinks"],
            "typeLabels": type_labels,
            "domain": domain_for_type_labels(
                type_labels, PURPOSE_PROJECTION),
        })
    return rows


_COMPONENT_RE = re.compile(r"ComponentInfo\{([^/}]+)/([^}]+)\}")


def ingest_appfilter(raw, source_id, into):
    root = ET.fromstring(raw)
    for item in root.iter("item"):
        match = _COMPONENT_RE.match(item.get("component", ""))
        if not match:
            continue
        package, activity = match.group(1), match.group(2)
        if not PACKAGE_RE.match(package):
            continue
        row = into.setdefault(package, {
            "packageName": package, "name": None,
            "mainActivity": activity, "sources": [],
        })
        if source_id not in row["sources"]:
            row["sources"].append(source_id)
        name = (item.get("name") or "").strip()
        if name and not row["name"]:
            row["name"] = re.sub(r"\s+", " ",
                                 name.replace("\xa0", " "))
    return into


def ingest_uad(raw):
    data = json.loads(raw)
    rows = []
    for package in sorted(data):
        if not PACKAGE_RE.match(package):
            continue
        entry = data[package]
        rows.append({
            "packageName": package,
            "list": entry.get("list"),
            "labels": entry.get("labels", []),
            "removal": entry.get("removal"),
        })
    return rows


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sources-dir", required=True)
    parser.add_argument("--out-dir", required=True)
    args = parser.parse_args(argv)
    sources = pathlib.Path(args.sources_dir).resolve()
    out = pathlib.Path(args.out_dir).resolve()
    if out == ROOT or ROOT in out.parents:
        print("refusing --out-dir inside the git repo; "
              "derived rows stay out-of-tree", file=sys.stderr)
        return 2
    out.mkdir(parents=True, exist_ok=True)
    manifest = {"version": 1, "sources": {}, "outputs": {}}
    raw_by_id = {}
    for source_id, filename in SOURCE_FILES.items():
        path = sources / filename
        if not path.is_file():
            print(f"missing source snapshot: {path}",
                  file=sys.stderr)
            return 2
        raw = path.read_bytes()
        raw_by_id[source_id] = raw
        digest = _sha256(raw)
        manifest["sources"][source_id] = {
            "file": filename, "bytes": len(raw),
            "sha256": digest, "license": LICENSES[source_id],
            "pinnedSha256": PINNED_SHA256.get(source_id),
            "pinMatches": (
                digest == PINNED_SHA256[source_id]
                if source_id in PINNED_SHA256 else None),
        }
    fdroid_rows = ingest_fdroid(raw_by_id["S1-fdroid"])
    wikidata_rows = ingest_wikidata(
        raw_by_id["S2-wikidata-packages"],
        raw_by_id["S2-wikidata-labels"],
        raw_by_id["S2-wikidata-types"])
    appfilter = {}
    ingest_appfilter(raw_by_id["S3-lawnicons"],
                     "S3-lawnicons", appfilter)
    ingest_appfilter(raw_by_id["S4-arcticons"],
                     "S4-arcticons", appfilter)
    appfilter_rows = [appfilter[p] for p in sorted(appfilter)]
    uad_rows = ingest_uad(raw_by_id["S5-uadng"])
    # Reproducible post-stratification weights (F-2):
    # bucket frequency of S2 domain-labeled packages that
    # also appear in S3/S4 icon catalogs.
    icon_packages = set(appfilter)
    bucket_counts = collections.Counter()
    for row in wikidata_rows:
        if row["domain"] and row["packageName"] in icon_packages:
            bucket_counts[PURPOSE_PROJECTION[row["domain"]]] += 1
    total = sum(bucket_counts.values())
    weights = {
        "version": 1,
        "definition": "S2-wikidata domain-labeled packages "
                      "intersect (S3-lawnicons union "
                      "S4-arcticons), by Purpose bucket",
        "total": total,
        "bucketCounts": dict(sorted(bucket_counts.items())),
        "bucketWeights": {
            bucket: (count / total if total else 0.0)
            for bucket, count in sorted(bucket_counts.items())
        },
    }
    for name, payload in [
        ("fdroid.json", {"rows": fdroid_rows}),
        ("wikidata.json", {"rows": wikidata_rows}),
        ("appfilter.json", {"rows": appfilter_rows}),
        ("uad.json", {"rows": uad_rows}),
        ("s2-icon-bucket-weights.json", weights),
    ]:
        manifest["outputs"][name] = {
            "sha256": _write(out, name, payload),
            "rows": len(payload.get("rows", [])) or total,
        }
    _write(out, "source-manifest.json", manifest)
    print(
        f"ingest OK: fdroid {len(fdroid_rows)} "
        f"({sum(1 for r in fdroid_rows if r['domain'])} labeled), "
        f"wikidata {len(wikidata_rows)} "
        f"({sum(1 for r in wikidata_rows if r['domain'])} labeled), "
        f"appfilter {len(appfilter_rows)}, uad {len(uad_rows)}, "
        f"s2-icon intersection {total}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
