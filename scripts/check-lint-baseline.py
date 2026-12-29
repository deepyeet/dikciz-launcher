#!/usr/bin/env python3
"""5A.2 Android Lint baseline discipline (see app/lint.xml).

Mechanical guards so the lint gate cannot be quietly re-hidden:

1. Baseline is shrink-only by exact per-id count. The pinned
   counts below must match app/lint-baseline.xml exactly:
   growing the baseline (regenerating it to absorb a new
   finding) fails, and shrinking it without lowering the pin
   in the same change also fails, so the pin only ever moves
   down, visibly, in review. Fix the finding or suppress it
   in code with a reason instead of baselining it.
2. The ignore set in app/lint.xml must match ALLOWED_IGNORES
   exactly. Quietly ignoring a check that started failing is
   the other way to hide a finding; adding an ignore means
   editing both files with a philosophy reason in lint.xml.
3. Optional --against <git-ref>: baseline entry SET must be a
   subset of the entry set at that ref (identity is
   id + first location file + message, line numbers ignored),
   so a same-count 1-for-1 swap of entries also fails. An
   unresolvable ref fails rather than skipping. The 5A.2
   re-baseline itself is the one exception: it regenerated
   the baseline under the new app/lint.xml config, so
   --against the pre-5A.2 base reports the new entries by
   design; use it against the merge base from then on.

Usage:
    python3 scripts/check-lint-baseline.py [--against REF]
    python3 scripts/check-lint-baseline.py --print
        Print the pinned-count dict for the current baseline
        (for lowering the pin after a genuine shrink).
"""
import argparse
import collections
import pathlib
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASELINE = ROOT / "app/lint-baseline.xml"
LINT_XML = ROOT / "app/lint.xml"

# Pinned 2026-12-23 from the Step-0 measurement in
# app/lint.xml: 258 existing findings under the enabled
# categories (257 dikcizDebug + 1 core-only
# NotificationPermission, see app/lint-baseline.xml).
# Lower these as findings are fixed; never raise.
# D30-8: 253 -> 150 (55 active errors fixed in code,
# 103 dead entries pruned, core NotificationPermission kept).
PINNED_COUNTS = {
    "AccessibilityFocus": 2,
    "BatteryLife": 1,
    "ClickableViewAccessibility": 5,
    "ContentDescription": 1,
    "CustomSplashScreen": 1,
    "DataExtractionRules": 1,
    "DiscouragedApi": 1,
    "DrawAllocation": 1,
    "DuplicateIncludedIds": 1,
    "InlinedApi": 12,
    "InvalidManifestAttribute": 57,
    "LockedOrientationActivity": 1,
    "MergeRootFrame": 1,
    "MissingPermission": 1,
    "NestedWeights": 1,
    "NotificationPermission": 1,
    "NewApi": 13,
    "NotifyDataSetChanged": 2,
    "ObsoleteSdkInt": 8,
    "Overdraw": 1,
    "RedundantLabel": 3,
    "RtlSymmetry": 1,
    "ScopedStorage": 1,
    "SdCardPath": 15,
    "StaticFieldLeak": 3,
    "UnusedAttribute": 3,
    "UnusedResources": 7,
    "UseCompatLoadingForDrawables": 1,
    "UseRequiresApi": 4,
    "UseSwitchCompatOrMaterialCode": 0,
}

ALLOWED_IGNORES = {
    "AndroidGradlePluginVersion",
    "ButtonStyle",
    "GradleDependency",
    "HardcodedText",
    "MissingTranslation",
    "MonochromeLauncherIcon",
    "OldTargetApi",
    "PluralsCandidate",
    "ReportShortcutUsage",
    "SetTextI18n",
    "TypographyDashes",
    "TypographyEllipsis",
    "TypographyFractions",
    "TypographyOther",
    "TypographyQuotes",
    "UseKtx",
    "ViewConstructor",
}


def baseline_entries(text):
    root = ET.fromstring(text)
    entries = []
    for issue in root.findall("issue"):
        location = issue.find("location")
        file = location.get("file", "") if location is not None else ""
        entries.append((issue.get("id", ""), file,
                        issue.get("message", "")))
    return entries


def ignore_ids(text):
    root = ET.fromstring(text)
    return {issue.get("id", "") for issue in root.findall("issue")
            if issue.get("severity") == "ignore"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--against", metavar="REF",
                        help="git ref whose baseline entry set "
                             "must be a superset of the current")
    parser.add_argument("--print", action="store_true",
                        dest="print_counts",
                        help="print PINNED_COUNTS for the "
                             "current baseline and exit")
    args = parser.parse_args()

    entries = baseline_entries(BASELINE.read_text())
    counts = dict(collections.Counter(e[0] for e in entries))

    if args.print_counts:
        for issue_id in sorted(counts):
            print(f'    "{issue_id}": {counts[issue_id]},')
        print(f"# total {len(entries)}", file=sys.stderr)
        return 0

    errors = []

    if counts != PINNED_COUNTS:
        for issue_id in sorted(set(counts) | set(PINNED_COUNTS)):
            actual = counts.get(issue_id, 0)
            pinned = PINNED_COUNTS.get(issue_id, 0)
            if actual != pinned:
                direction = ("grew; fix or suppress in code "
                             "with a reason, never regenerate "
                             "the baseline to absorb findings"
                             if actual > pinned else
                             "shrank; lower the pin in "
                             "scripts/check-lint-baseline.py in "
                             "the same change so it cannot "
                             "regrow")
                errors.append(
                    f"baseline: {issue_id} count {actual} != "
                    f"pinned {pinned} ({direction})")

    ignores = ignore_ids(LINT_XML.read_text())
    if ignores != ALLOWED_IGNORES:
        for issue_id in sorted(ignores - ALLOWED_IGNORES):
            errors.append(
                f"lint.xml: new ignore {issue_id!r} not in "
                "ALLOWED_IGNORES; ignoring a check needs a "
                "philosophy reason in app/lint.xml and a "
                "matching edit here, in review")
        for issue_id in sorted(ALLOWED_IGNORES - ignores):
            errors.append(
                f"lint.xml: ignore {issue_id!r} removed but "
                "still in ALLOWED_IGNORES; update both")

    if args.against is not None:
        resolved = subprocess.run(
            ["git", "rev-parse", "--verify", "-q",
             f"{args.against}^{{commit}}"],
            cwd=ROOT, capture_output=True, text=True)
        if resolved.returncode != 0:
            errors.append(
                f"baseline: --against ref {args.against!r} "
                "does not resolve to a commit; refusing to "
                "skip the shrink-only check")
        else:
            shown = subprocess.run(
                ["git", "show",
                 f"{args.against}:app/lint-baseline.xml"],
                cwd=ROOT, capture_output=True, text=True)
            old = collections.Counter(
                baseline_entries(shown.stdout)) \
                if shown.returncode == 0 else collections.Counter()
            new = collections.Counter(entries)
            for entry in sorted((new - old).elements()):
                errors.append(
                    f"baseline: new entry {entry[0]} in "
                    f"{entry[1]} vs {args.against}; "
                    "shrink-only by entry set, never swap "
                    "entries to hide findings")

    if errors:
        for error in errors:
            print(error, file=sys.stderr)
        return 1
    print(f"lint baseline OK: {len(entries)} entries, "
          f"{len(counts)} ids, {len(ignores)} ignores pinned")
    return 0


if __name__ == "__main__":
    sys.exit(main())
