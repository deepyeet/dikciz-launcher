#!/usr/bin/env python3
"""P3a-S0 SEMANTIC_SETTINGS inventory + no-removal ratchet.

Scans ``app/src/dikciz/kotlin`` for ``SEMANTIC_SETTINGS_*``
constant definitions (``const val`` / ``val`` declarations, not
usages or imports) and maintains the sorted inventory at
``app/src/testDikcizDebug/resources/
semantic-settings-inventory-v1.json`` as a JSON list of
``{"id", "file", "line"}`` objects (file is repo-relative).

The inventory is the contract P3a must preserve: existing Power
settings semantic IDs may not be removed or renamed silently.
Additions are allowed (new settings rows land in other units
without sharing this file); regenerating the inventory is a
deliberate P3a step, not a per-unit obligation.

Usage:
    python3 scripts/gen-semantic-settings-inventory.py
        Rewrite the inventory from the current source tree.
    python3 scripts/gen-semantic-settings-inventory.py --check
        Print added (in code, not inventoried) and removed
        (inventoried, no longer defined) IDs. Exit 1 only when
        removals exist; additions print but exit 0. File/line
        drift alone never fails the check.
"""

import argparse
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE_ROOT = ROOT / "app/src/dikciz/kotlin"
INVENTORY = (
    ROOT
    / "app/src/testDikcizDebug/resources"
    / "semantic-settings-inventory-v1.json"
)
DEFINITION_RE = re.compile(
    r"\b(?:const\s+)?val\s+(SEMANTIC_SETTINGS_[A-Z0-9_]+)\b"
)


def scan_definitions():
    """Return sorted [{id, file, line}] for every definition."""
    entries = []
    for path in sorted(SOURCE_ROOT.rglob("*.kt")):
        relative = path.relative_to(ROOT).as_posix()
        for line_number, line in enumerate(
            path.read_text(encoding="utf-8").splitlines(), start=1
        ):
            for match in DEFINITION_RE.finditer(line):
                entries.append(
                    {
                        "id": match.group(1),
                        "file": relative,
                        "line": line_number,
                    }
                )
    entries.sort(key=lambda e: (e["id"], e["file"], e["line"]))
    return entries


def load_inventory_ids():
    data = json.loads(INVENTORY.read_text(encoding="utf-8"))
    return [entry["id"] for entry in data]


def write_inventory(entries):
    INVENTORY.parent.mkdir(parents=True, exist_ok=True)
    INVENTORY.write_text(
        json.dumps(entries, indent=2) + "\n", encoding="utf-8"
    )
    print(
        f"wrote {len(entries)} SEMANTIC_SETTINGS definitions "
        f"to {INVENTORY.relative_to(ROOT).as_posix()}"
    )
    return 0


def check_inventory(entries):
    if not INVENTORY.is_file():
        print(
            "semantic-settings inventory missing: "
            f"{INVENTORY.relative_to(ROOT).as_posix()} "
            "(regenerate with scripts/gen-semantic-settings-"
            "inventory.py)",
            file=sys.stderr,
        )
        return 1
    inventoried = load_inventory_ids()
    code_ids = [entry["id"] for entry in entries]
    added = sorted(set(code_ids) - set(inventoried))
    removed = sorted(set(inventoried) - set(code_ids))
    for semantic_id in added:
        print(f"added (not yet inventoried): {semantic_id}")
    for semantic_id in removed:
        print(
            f"removed or renamed: {semantic_id}",
            file=sys.stderr,
        )
    print(
        f"semantic-settings inventory: {len(inventoried)} "
        f"inventoried, {len(set(code_ids))} defined in code, "
        f"{len(added)} added, {len(removed)} removed"
    )
    if removed:
        print(
            "SEMANTIC_SETTINGS contracts must not be removed or "
            "renamed; restore the ID or regenerate the inventory "
            "in a deliberate P3a change",
            file=sys.stderr,
        )
        return 1
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--check",
        action="store_true",
        help="fail only on removed/renamed inventoried IDs",
    )
    args = parser.parse_args()
    entries = scan_definitions()
    if not entries:
        print(
            f"no SEMANTIC_SETTINGS definitions found under "
            f"{SOURCE_ROOT.relative_to(ROOT).as_posix()}",
            file=sys.stderr,
        )
        return 1
    if args.check:
        return check_inventory(entries)
    return write_inventory(entries)


if __name__ == "__main__":
    sys.exit(main())
