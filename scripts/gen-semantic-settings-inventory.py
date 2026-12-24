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
P3a-T1 additionally pins every constant's VALUE (prefixes
included) in ``semantic-settings-values-v1.json``: a changed
prefix breaks automations that construct IDs from it, so
``--check`` fails on a changed, removed, or additional
definition until both files are regenerated deliberately.

Usage:
    python3 scripts/gen-semantic-settings-inventory.py
        Rewrite the inventory from the current source tree.
    python3 scripts/gen-semantic-settings-inventory.py --check
        Fail when the defined set or any pinned value differs
        from the inventory/values files. File/line drift alone
        never fails the check.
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
VALUES = (
    ROOT
    / "app/src/testDikcizDebug/resources"
    / "semantic-settings-values-v1.json"
)
DEFINITION_RE = re.compile(
    r"\b(?:const\s+)?val\s+(SEMANTIC_SETTINGS_[A-Z0-9_]+)\b"
)
VALUE_RE = re.compile(
    r"\bconst\s+val\s+(SEMANTIC_SETTINGS_[A-Z0-9_]+)\s*=\s*"
    r'([^\n]+(?:\n\s*"[^"]*")?)'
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


def scan_values():
    """Resolve every SEMANTIC_SETTINGS_* const value.

    Values are string literals, ``"${PREFIX}suffix"`` templates,
    or ``PREFIX + "suffix"`` concatenations of earlier constants.
    Unresolvable definitions are returned as None so the check
    fails loudly instead of pinning a guess.
    """
    expressions = {}
    for path in sorted(SOURCE_ROOT.rglob("*.kt")):
        for match in VALUE_RE.finditer(
            path.read_text(encoding="utf-8")
        ):
            expressions[match.group(1)] = match.group(2).strip()
    values = {}

    def resolve(expression):
        expression = expression.strip()
        literal = re.fullmatch(r'"(.*)"', expression, re.S)
        if literal:
            text = literal.group(1)
            text = re.sub(
                r"\$\{([A-Z0-9_]+)\}",
                lambda m: values.get(m.group(1), f"<{m.group(1)}>"),
                text,
            )
            return re.sub(
                r"\$([A-Z0-9_]+)",
                lambda m: values.get(m.group(1), f"<{m.group(1)}>"),
                text,
            )
        parts = []
        for part in expression.split("+"):
            part = part.strip()
            if part.startswith('"'):
                parts.append(resolve(part))
            else:
                parts.append(values.get(part, f"<{part}>"))
        return "".join(parts)

    for _ in range(8):
        for name, expression in expressions.items():
            value = resolve(expression)
            if "<" not in value:
                values[name] = value
    return {
        name: values.get(name) for name in sorted(expressions)
    }


def load_inventory_ids():
    data = json.loads(INVENTORY.read_text(encoding="utf-8"))
    return [entry["id"] for entry in data]


def write_inventory(entries):
    INVENTORY.parent.mkdir(parents=True, exist_ok=True)
    INVENTORY.write_text(
        json.dumps(entries, indent=2) + "\n", encoding="utf-8"
    )
    values = scan_values()
    unresolved = [n for n, v in values.items() if v is None]
    if unresolved:
        print(
            f"unresolvable SEMANTIC_SETTINGS values: {unresolved}",
            file=sys.stderr,
        )
        return 1
    VALUES.write_text(
        json.dumps(values, indent=2) + "\n", encoding="utf-8"
    )
    print(
        f"wrote {len(entries)} SEMANTIC_SETTINGS definitions "
        f"to {INVENTORY.relative_to(ROOT).as_posix()} and "
        f"{len(values)} pinned values to "
        f"{VALUES.relative_to(ROOT).as_posix()}"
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
    failed = bool(removed or added)
    if not VALUES.is_file():
        print(
            "semantic-settings values file missing: "
            f"{VALUES.relative_to(ROOT).as_posix()}",
            file=sys.stderr,
        )
        return 1
    pinned = json.loads(VALUES.read_text(encoding="utf-8"))
    current = scan_values()
    for name in sorted(set(pinned) | set(current)):
        if pinned.get(name) != current.get(name):
            print(
                f"value changed: {name} pinned="
                f"{pinned.get(name)!r} code={current.get(name)!r}",
                file=sys.stderr,
            )
            failed = True
    print(
        f"semantic-settings values: {len(pinned)} pinned, "
        f"{len(current)} defined"
    )
    if failed:
        print(
            "SEMANTIC_SETTINGS contracts must not be removed, "
            "renamed, revalued, or added silently; restore the "
            "ID/value or regenerate both files in a deliberate "
            "P3a change",
            file=sys.stderr,
        )
        return 1
    return 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--check",
        action="store_true",
        help="fail on removed/added/revalued inventoried IDs",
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
