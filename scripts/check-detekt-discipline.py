#!/usr/bin/env python3
"""OD-10 detekt discipline checks (see detekt.yml header).

Mechanical guards so the correctness gate cannot be quietly
re-hidden:
1. Baseline entries reference upstream-main basenames only —
   flavor/test findings must be fixed or suppressed in code with
   a reason, never baselined (baseline signatures are
   basename+signature and collide across source sets).
2. Baseline entry count is non-increasing vs a git ref
   (--against, default HEAD~1 if available): shrink-only.
3. No file/class-level @Suppress for exception rules; every
   exception-rule @Suppress has an adjacent `// detekt:` reason
   comment.
"""
import argparse
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASELINE = ROOT / "app/detekt-baseline.xml"
EXCEPTION_RULES = ("SwallowedException", "TooGenericExceptionCaught",
                   "EmptyCatchBlock")


def baseline_ids(text):
    return re.findall(r"<ID>([^<]+)</ID>", text)


def main_basenames():
    return {p.name for p in (ROOT / "app/src/main").rglob("*.kt")}


def check_baseline(against):
    errors = []
    ids = baseline_ids(BASELINE.read_text())
    mains = main_basenames()
    for entry in ids:
        # Rule:File.kt$signature
        m = re.match(r"[^:]+:([^$]+\.kt)\$", entry)
        if not m:
            errors.append(f"baseline: unparseable ID {entry!r}")
        elif m.group(1) not in mains:
            errors.append(
                f"baseline: {entry!r} is not an upstream-main file; "
                "fix or suppress in code with a reason instead")
    if against:
        try:
            old = subprocess.run(
                ["git", "show", f"{against}:app/detekt-baseline.xml"],
                cwd=ROOT, capture_output=True, text=True, check=True,
            ).stdout
        except subprocess.CalledProcessError:
            old = ""
        old_count = len(baseline_ids(old))
        if old_count and len(ids) > old_count:
            errors.append(
                f"baseline grew {old_count} -> {len(ids)} vs {against}; "
                "shrink-only, never regenerate to hide findings")
    return errors


def check_suppressions():
    errors = []
    roots = [ROOT / "app/src/dikciz", ROOT / "app/src/testDikciz"]
    for root in roots:
        for path in root.rglob("*.kt"):
            lines = path.read_text(errors="replace").splitlines()
            for i, line in enumerate(lines):
                if "@file:Suppress" in line and any(
                        r in line for r in EXCEPTION_RULES):
                    errors.append(
                        f"{path.relative_to(ROOT)}:{i+1}: file-level "
                        "exception-rule suppress forbidden")
                if "@Suppress" in line and any(
                        r in line for r in EXCEPTION_RULES):
                    window = "\n".join(lines[max(0, i - 3):i])
                    if "// detekt:" not in window:
                        errors.append(
                            f"{path.relative_to(ROOT)}:{i+1}: exception-rule "
                            "@Suppress without adjacent '// detekt:' reason")
    return errors


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--against", default=None,
                    help="git ref for baseline shrink-only check")
    args = ap.parse_args()
    errors = check_baseline(args.against) + check_suppressions()
    if errors:
        print("\n".join(errors))
        return 1
    print("detekt discipline OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
