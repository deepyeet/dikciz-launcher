#!/usr/bin/env python3
"""Gate the D29-16 hand-written domain prior asset.

At most 16 KB, basis hand-written, sparse 40-domain
table: at most 6 targets per source, integer values
0..100, one-line human reason per entry. Shadow
measurement only; this checker is the contract that
keeps the asset honest and small.
"""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "scripts/category_classifier"))
from build_real_corpus import DOMAINS  # noqa: E402

ASSET = ROOT / "app/src/dikciz/assets/graph/domain-prior-v1.json"
MAX_BYTES = 16 * 1024
MAX_TARGETS = 6


def main():
    errors = []
    raw = ASSET.read_bytes()
    if len(raw) > MAX_BYTES:
        errors.append(f"domain prior {len(raw)} B > 16 KB cap")
    data = json.loads(raw)
    if data.get("version") != 1:
        errors.append("domain prior version != 1")
    if data.get("basis") != "hand-written":
        errors.append("domain prior basis must be hand-written")
    prior = data.get("prior", {})
    entries = 0
    for source, targets in prior.items():
        if source not in DOMAINS:
            errors.append(f"unknown source domain {source}")
        if not isinstance(targets, dict) or not targets:
            errors.append(f"{source}: empty target map")
            continue
        if len(targets) > MAX_TARGETS:
            errors.append(
                f"{source}: {len(targets)} targets > {MAX_TARGETS}")
        for target, value in targets.items():
            entries += 1
            if target not in DOMAINS:
                errors.append(f"{source}: unknown target {target}")
            if target == source:
                errors.append(f"{source}: self prior entry")
            if (not isinstance(value, list) or len(value) != 2
                    or not isinstance(value[0], int)
                    or not 0 <= value[0] <= 100
                    or not isinstance(value[1], str)
                    or not value[1].strip()
                    or len(value[1]) > 80
                    or "\n" in value[1]):
                errors.append(
                    f"{source}->{target}: bad [value, reason] {value!r}")
    if errors:
        for error in errors[:50]:
            print(f"FAIL {error}")
        return 1
    print(f"check-graph-prior OK: {len(prior)} sources, "
          f"{entries} entries, {len(raw)} B, basis hand-written")
    return 0


if __name__ == "__main__":
    sys.exit(main())
