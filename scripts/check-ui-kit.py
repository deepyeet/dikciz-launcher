#!/usr/bin/env python3
"""PL-1.8 kit counter (plan 1.1/1.8).

Only the kit draws: outside U/ (dikciz/ui/) nobody writes a
colour, a text size, an AlertDialog or a toast. This script
counts the exceptions per kind and the count may only fall:
counts must not exceed scripts/ui-kit-baseline.json, which
--record rewrites at the current (lower) counts. Raising a
baseline number is a review-visible edit, never automatic:
--record refuses to raise any count.

Kinds: colours, textSizes, alertDialogs, toasts, buttons
(bare Button( constructions, not setPositiveButton),
fixedEnglish. Remaining toasts must also be named with a
reason in the baseline's toastAllowlist (file -> reason);
a toast in a file not named there fails (PL-1.7b).
"""
import argparse
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SOURCE = ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz"
KIT = SOURCE / "ui"
BASELINE = ROOT / "scripts/ui-kit-baseline.json"

PATTERNS = {
    "colours": re.compile(
        r"0x[0-9A-Fa-f]{8}\b|Color\.parseColor|R\.color\.dikciz|"
        r"setTextColor\(0x|setBackgroundColor\(0x"
    ),
    "textSizes": re.compile(r"(?<![\w])textSize\s*=|setTextSize\("),
    "alertDialogs": re.compile(r"AlertDialog"),
    "toasts": re.compile(r"Toast\.makeText"),
    "buttons": re.compile(r"(?<![A-Za-z])Button\("),
    "fixedEnglish": re.compile(
        r'\btext\s*=\s*"[A-Za-z]|setTitle\("[A-Za-z]|'
        r'setMessage\("[A-Za-z]|\bhint\s*=\s*"[A-Za-z]|'
        r'contentDescription\s*=\s*"[A-Za-z]'
    ),
}


def count() -> tuple[dict, dict]:
    counts = {kind: 0 for kind in PATTERNS}
    toast_files: dict[str, int] = {}
    for path in sorted(SOURCE.rglob("*.kt")):
        if KIT in path.parents:
            continue
        text = path.read_text()
        # Strip line comments so prose about a pattern is
        # not counted as using it.
        text = re.sub(r"//.*", "", text)
        for kind, pattern in PATTERNS.items():
            hits = len(pattern.findall(text))
            counts[kind] += hits
            if kind == "toasts" and hits:
                toast_files[path.name] = hits
    return counts, toast_files


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--record",
        action="store_true",
        help="rewrite baseline at current counts (never raises)",
    )
    args = parser.parse_args()
    counts, toast_files = count()
    baseline = (
        json.loads(BASELINE.read_text()) if BASELINE.exists() else {}
    )
    old_counts = baseline.get("counts", {})
    allowlist = baseline.get("toastAllowlist", {})
    if args.record:
        raised = {
            kind: (old_counts.get(kind, 0), counts[kind])
            for kind in counts
            if counts[kind] > old_counts.get(kind, 0) and old_counts
        }
        if raised:
            print(f"refusing to raise baseline: {raised}", file=sys.stderr)
            return 1
        BASELINE.write_text(
            json.dumps(
                {"counts": counts, "toastAllowlist": allowlist},
                indent=2,
                sort_keys=True,
            )
            + "\n"
        )
        print(f"ui-kit baseline recorded: {counts}")
        return 0
    failures = []
    for kind, value in counts.items():
        limit = old_counts.get(kind)
        if limit is None:
            failures.append(f"{kind}: no baseline (run --record)")
        elif value > limit:
            failures.append(
                f"{kind}: {value} exceeds baseline {limit} "
                "(only the kit draws; count may only fall)"
            )
    if allowlist:
        unnamed = {
            name: hits
            for name, hits in toast_files.items()
            if name not in allowlist
        }
        if unnamed:
            failures.append(
                f"toasts not named with a reason: {unnamed}"
            )
    print(f"ui-kit counts: {counts}")
    print(f"ui-kit baseline: {old_counts}")
    if toast_files:
        print(f"remaining toasts by file: {toast_files}")
    if failures:
        for failure in failures:
            print(f"FAIL {failure}", file=sys.stderr)
        return 1
    print("ui-kit counter OK (shrink-only)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
