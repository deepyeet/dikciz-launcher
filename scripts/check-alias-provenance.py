#!/usr/bin/env python3
"""AN-PR1a provenance + crowding gate (E6 window 2026-12-24 §1).

Every package in assets/search/app-aliases.json must appear in
R/alias-provenance-ids-v1.json with at least one source, every
source must carry URL, commit or timestamp, licence and SHA-256,
and no provenance package may be absent from the catalog.
Crowding: on the fixed 200-app phone in
R/alias-crowding-phone-v1.json, no catalog term may bring more
than 15 catalog rows.

Confirmed means: the ID appears in at least one of these lists.
It does not mean that the app is available today or that the
words fit.
"""
import collections
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
CATALOG = ROOT / "app/src/dikciz/assets/search/app-aliases.json"
RESOURCES = ROOT / "app/src/testDikcizDebug/resources"
PROVENANCE = RESOURCES / "alias-provenance-ids-v1.json"
PHONE = RESOURCES / "alias-crowding-phone-v1.json"
MAX_PROVENANCE_BYTES = 1024 * 1024
MAX_CROWDING_ROWS = 15


def check(catalog_path=CATALOG, provenance_path=PROVENANCE,
          phone_path=PHONE):
    errors = []
    catalog = json.loads(pathlib.Path(catalog_path).read_text())
    entries = catalog.get("entries", [])
    catalog_packages = [e.get("packageName", "") for e in entries]
    if len(catalog_packages) != len(set(catalog_packages)):
        errors.append("duplicate packageName in catalog")

    raw = pathlib.Path(provenance_path).read_bytes()
    if len(raw) > MAX_PROVENANCE_BYTES:
        errors.append(
            f"provenance {len(raw)} B > {MAX_PROVENANCE_BYTES} B")
    provenance = json.loads(raw)
    sources = provenance.get("sources", {})
    for source_id, meta in sources.items():
        for field in ("url", "licence", "sha256"):
            if not meta.get(field):
                errors.append(f"source {source_id}: missing {field}")
        if not (meta.get("commit") or meta.get("downloadedUtc")
                or meta.get("repoTimestampUtc")):
            errors.append(
                f"source {source_id}: missing commit/timestamp")
    packages = provenance.get("packages", {})
    for package in catalog_packages:
        package_sources = packages.get(package)
        if not package_sources:
            errors.append(f"{package}: no provenance source")
            continue
        for source_id in package_sources:
            if source_id not in sources:
                errors.append(
                    f"{package}: unknown source {source_id}")
    for package in packages:
        if package not in set(catalog_packages):
            errors.append(
                f"{package}: in provenance, not in catalog")
    corrections = provenance.get("corrections", {})
    if len(set(corrections.values())) != len(corrections):
        errors.append("correction targets are not unique")
    for old, new in corrections.items():
        if old in set(catalog_packages):
            errors.append(f"corrected-away {old} still in catalog")
        if new not in set(catalog_packages):
            errors.append(f"correction target {new} not in catalog")

    phone = json.loads(pathlib.Path(phone_path).read_text())
    phone_packages = phone.get("phone200", [])
    if len(phone_packages) != 200:
        errors.append(
            f"crowding phone has {len(phone_packages)} apps, not 200")
    if len(set(phone_packages)) != len(phone_packages):
        errors.append("crowding phone has duplicate packages")
    by_package = {e["packageName"]: e for e in entries}
    rows = collections.Counter()
    for package in phone_packages:
        entry = by_package.get(package)
        if entry:
            for alias in entry.get("aliases", []):
                rows[alias.get("term", "")] += 1
    for term, count in sorted(rows.items()):
        if count > MAX_CROWDING_ROWS:
            errors.append(
                f"crowding: term {term!r} brings {count} rows "
                f"> {MAX_CROWDING_ROWS}")
    return errors, len(catalog_packages), rows


def main() -> int:
    errors, count, rows = check()
    if errors:
        for error in errors[:50]:
            print(f"FAIL {error}")
        print(f"check-alias-provenance: {len(errors)} errors")
        return 1
    worst = rows.most_common(1)[0] if rows else ("-", 0)
    print(
        f"check-alias-provenance OK: {count} packages confirmed, "
        f"crowding worst term {worst[0]!r} {worst[1]} rows "
        f"(<= {MAX_CROWDING_ROWS}) on the 200-app phone")
    return 0


if __name__ == "__main__":
    sys.exit(main())
