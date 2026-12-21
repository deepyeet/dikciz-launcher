#!/usr/bin/env python3
"""OD-10 detekt discipline checks (see detekt.yml header).

Mechanical guards so the correctness gate cannot be quietly
re-hidden:
1. Baseline entries reference upstream-main basenames only —
   flavor/test findings must be fixed or suppressed in code with
   a reason, never baselined (baseline signatures are
   basename+signature and collide across source sets).
2. Baseline is shrink-only by entry SET vs a git ref
   (--against): any entry not present at that ref fails, even
   if another entry was removed in the same change (no 1-for-1
   swaps). --against is required in CI (CI env set) and an
   unresolvable ref fails rather than skipping the check.
3. No file/class-level @Suppress for exception rules; every
   exception-rule @Suppress (multi-line blocks included) has an
   adjacent non-empty `// detekt:` reason comment within the
   3 lines above it.
4. Ignored-catch ratchet: `catch (ignored|_|expected ...)`
   evades SwallowedException via allowedExceptionNameRegex, so
   sites without an adjacent non-empty `// detekt:` reason
   (within 3 lines above the catch) are counted and must not
   exceed scripts/detekt-ignored-catch-floor.txt. New silent
   swallows need a reason comment; raising the floor means
   editing that file, visible in review. Lowering it as sites
   gain reasons (or are removed) is always allowed.
5. No System.exit / exitProcess in flavor/test sources. This
   was ForbiddenMethodCall in detekt.yml, but that rule needs
   type resolution and is dead config on the plain detekt
   task (proven 2026-12-21: planted System.exit, detekt
   exit 0, zero findings), so the ban is a grep here.
   Comments are excluded; string literals are not.
"""
import argparse
import os
import pathlib
import re
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
BASELINE = ROOT / "app/detekt-baseline.xml"
IGNORED_CATCH_FLOOR = ROOT / "scripts/detekt-ignored-catch-floor.txt"
EXCEPTION_RULES = ("SwallowedException", "TooGenericExceptionCaught",
                   "EmptyCatchBlock")
SOURCE_ROOTS = [ROOT / "app/src/dikciz", ROOT / "app/src/testDikciz"]
# A reason is `// detekt:` followed by actual text, not a bare
# marker.
REASON_RE = re.compile(r"//\s*detekt:\s*\S")
IGNORED_CATCH_RE = re.compile(r"\bcatch\s*\(\s*(?:ignored|_|expected)\b")
FORBIDDEN_EXIT_RE = re.compile(r"\bSystem\s*\.\s*exit\b|\bexitProcess\b")
SUPPRESS_RE = re.compile(r"@(file:)?Suppress\b(?!Lint)")
# Declaration that turns a @Suppress into a blanket class-level
# waiver, allowing leading modifiers (data/sealed/enum/value/
# annotation class, private companion object, ...).
CLASS_DECL_RE = re.compile(
    r"^(?:(?:private|internal|public|protected|abstract|final|"
    r"open|sealed|data|inner|value|enum|annotation|expect|"
    r"actual)\s+)*(?:class|object|interface|companion)\b")


def baseline_ids(text):
    return re.findall(r"<ID>([^<]+)</ID>", text)


def main_basenames():
    return {p.name for p in (ROOT / "app/src/main").rglob("*.kt")}


def has_reason(lines, i):
    """Non-empty `// detekt:` reason within 3 lines above i."""
    return any(REASON_RE.search(line)
               for line in lines[max(0, i - 3):i])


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
    if len(ids) != len(set(ids)):
        dupes = sorted({e for e in ids if ids.count(e) > 1})
        errors.append(f"baseline: duplicate entries {dupes!r}")
    if against is not None:
        resolved = subprocess.run(
            ["git", "rev-parse", "--verify", "-q",
             f"{against}^{{commit}}"],
            cwd=ROOT, capture_output=True, text=True)
        if resolved.returncode != 0:
            errors.append(
                f"baseline: --against ref {against!r} does not "
                "resolve to a commit; refusing to skip the "
                "shrink-only check (fetch full history, "
                "fetch-depth: 0)")
            return errors
        shown = subprocess.run(
            ["git", "show", f"{against}:app/detekt-baseline.xml"],
            cwd=ROOT, capture_output=True, text=True)
        # A ref with no baseline file yet has an empty old set,
        # so every current entry counts as an addition.
        old_ids = set(baseline_ids(shown.stdout)) \
            if shown.returncode == 0 else set()
        for entry in sorted(set(ids) - old_ids):
            errors.append(
                f"baseline: new entry {entry!r} vs {against}; "
                "shrink-only by entry set, never regenerate or "
                "swap entries to hide findings")
    return errors


def suppress_block(lines, start, match):
    """Join a (possibly multi-line) @Suppress(...) block.

    Returns (block_text, end_line_index, remainder) where
    remainder is any code after the closing paren on the end
    line. Parentheses inside string literals are ignored.
    """
    text = []
    depth = 0
    seen_paren = False
    in_string = False
    escaped = False
    i = start
    col = match.start()
    while i < len(lines):
        line = lines[i]
        j = col if i == start else 0
        while j < len(line):
            ch = line[j]
            text.append(ch)
            if in_string:
                if escaped:
                    escaped = False
                elif ch == "\\":
                    escaped = True
                elif ch == '"':
                    in_string = False
            elif ch == '"':
                in_string = True
            elif ch == "(":
                depth += 1
                seen_paren = True
            elif ch == ")":
                depth -= 1
                if seen_paren and depth == 0:
                    return "".join(text), i, line[j + 1:].strip()
            j += 1
        if not seen_paren:
            # Bare @Suppress with no argument list on its line.
            return "".join(text), i, line[match.end():].strip()
        text.append("\n")
        i += 1
    # Unterminated block: treat the rest of the file as the
    # block so its rules are still checked.
    return "".join(text), len(lines) - 1, ""


def next_declaration(lines, end, remainder):
    """First code the annotation at `end` applies to.

    Skips blank/comment lines and further annotations
    (including multi-line ones). Code trailing the closing
    paren on the same line is the declaration.
    """
    if remainder and not remainder.startswith("//"):
        return remainder
    i = end + 1
    while i < len(lines):
        stripped = lines[i].strip()
        if not stripped or stripped.startswith("//") \
                or stripped.startswith("/*") \
                or stripped.startswith("*"):
            i += 1
            continue
        m = re.match(r"\s*@[\w:]+", lines[i])
        if m:
            # Skip this annotation (it may span lines); any
            # code after it on its end line is the declaration.
            _, ann_end, ann_remainder = suppress_block(lines, i, m)
            if ann_remainder and not ann_remainder.startswith("//"):
                return ann_remainder
            i = ann_end + 1
            continue
        return stripped
    return ""


def check_suppressions():
    errors = []
    for root in SOURCE_ROOTS:
        for path in sorted(root.rglob("*.kt")):
            lines = path.read_text(errors="replace").splitlines()
            rel = path.relative_to(ROOT)
            for i, line in enumerate(lines):
                for m in SUPPRESS_RE.finditer(line):
                    block, end, remainder = suppress_block(
                        lines, i, m)
                    if not any(r in block for r in EXCEPTION_RULES):
                        continue
                    if m.group(1):
                        errors.append(
                            f"{rel}:{i+1}: file-level exception-"
                            "rule suppress forbidden")
                        continue
                    decl = next_declaration(lines, end, remainder)
                    if CLASS_DECL_RE.match(decl):
                        errors.append(
                            f"{rel}:{i+1}: class-level exception-"
                            f"rule suppress forbidden ({decl!r}); "
                            "suppress per function with a reason")
                    if not has_reason(lines, i):
                        errors.append(
                            f"{rel}:{i+1}: exception-rule "
                            "@Suppress without non-empty "
                            "'// detekt:' reason within 3 lines "
                            "above")
    return errors


def strip_comments(text):
    """Blank out // and /* */ comments, preserving lines.

    Kotlin block comments nest. Comment markers inside string
    or char literals do not start a comment (so a URL string
    cannot hide code after it on the same line); the literal
    contents themselves are kept and still searched.
    """
    out = []
    i, n = 0, len(text)
    block_depth = 0
    in_line_comment = False
    in_string = in_raw_string = in_char = False
    escaped = False
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if in_line_comment:
            if ch == "\n":
                in_line_comment = False
                out.append(ch)
            else:
                out.append(" ")
            i += 1
        elif block_depth:
            if ch == "/" and nxt == "*":
                block_depth += 1
                out += [" ", " "]
                i += 2
            elif ch == "*" and nxt == "/":
                block_depth -= 1
                out += [" ", " "]
                i += 2
            else:
                out.append("\n" if ch == "\n" else " ")
                i += 1
        elif in_raw_string:
            out.append(ch)
            if text.startswith('"""', i):
                out += ['"', '"']
                i += 3
                in_raw_string = False
            else:
                i += 1
        elif in_string or in_char:
            out.append(ch)
            if escaped:
                escaped = False
            elif ch == "\\":
                escaped = True
            elif in_string and ch == '"':
                in_string = False
            elif in_char and ch == "'":
                in_char = False
            i += 1
        elif ch == "/" and nxt == "/":
            in_line_comment = True
            out += [" ", " "]
            i += 2
        elif ch == "/" and nxt == "*":
            block_depth = 1
            out += [" ", " "]
            i += 2
        elif text.startswith('"""', i):
            in_raw_string = True
            out += ['"', '"', '"']
            i += 3
        elif ch == '"':
            in_string = True
            out.append(ch)
            i += 1
        elif ch == "'":
            in_char = True
            out.append(ch)
            i += 1
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def check_forbidden_exit():
    errors = []
    for root in SOURCE_ROOTS:
        for path in sorted(root.rglob("*.kt")):
            rel = path.relative_to(ROOT)
            code = strip_comments(
                path.read_text(errors="replace"))
            for i, line in enumerate(code.splitlines()):
                if FORBIDDEN_EXIT_RE.search(line):
                    errors.append(
                        f"{rel}:{i+1}: System.exit/exitProcess "
                        "forbidden in flavor/test sources; the "
                        "launcher must never exit the process, "
                        "use lifecycle instead")
    return errors


def count_unreasoned_ignored_catches():
    count = 0
    for root in SOURCE_ROOTS:
        for path in sorted(root.rglob("*.kt")):
            lines = path.read_text(errors="replace").splitlines()
            for i, line in enumerate(lines):
                if IGNORED_CATCH_RE.search(line) \
                        and not has_reason(lines, i):
                    count += 1
    return count


def check_ignored_catch_ratchet():
    errors = []
    count = count_unreasoned_ignored_catches()
    try:
        floor = None
        for line in IGNORED_CATCH_FLOOR.read_text().splitlines():
            stripped = line.strip()
            if stripped and not stripped.startswith("#"):
                floor = int(stripped)
                break
        if floor is None:
            raise ValueError("no count in file")
    except (OSError, ValueError) as exc:
        errors.append(
            f"ignored-catch ratchet: cannot read floor from "
            f"{IGNORED_CATCH_FLOOR.relative_to(ROOT)} ({exc}); "
            "refusing to skip the check")
        return errors, count, None
    if count > floor:
        errors.append(
            f"ignored-catch ratchet: {count} catch "
            "(ignored|_|expected) sites without a '// detekt:' "
            f"reason exceeds floor {floor}; add a reason "
            "comment within 3 lines above each new silent "
            "swallow, or raise "
            f"{IGNORED_CATCH_FLOOR.relative_to(ROOT)} in the "
            "same change so the increase is reviewed")
    return errors, count, floor


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--against", default=None,
                    help="git ref for baseline shrink-only check "
                         "(required in CI)")
    args = ap.parse_args()
    errors = []
    if args.against is None and os.environ.get("CI"):
        errors.append(
            "--against is required in CI; pass the merge-base "
            "of the PR base / push before SHA so the baseline "
            "shrink-only check cannot be silently skipped")
    errors += check_baseline(args.against)
    errors += check_suppressions()
    errors += check_forbidden_exit()
    ratchet_errors, count, floor = check_ignored_catch_ratchet()
    errors += ratchet_errors
    if errors:
        print("\n".join(errors))
        return 1
    print(f"detekt discipline OK (ignored-catch sites without "
          f"reason: {count}, floor: {floor})")
    if floor is not None and count < floor:
        print(f"note: count is below the floor; lower "
              f"{IGNORED_CATCH_FLOOR.relative_to(ROOT)} to "
              f"{count} to lock in the improvement")
    return 0


if __name__ == "__main__":
    sys.exit(main())
