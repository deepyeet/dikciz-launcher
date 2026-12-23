#!/usr/bin/env python3
"""Lint assets/search/app-aliases.json (P5b Add 6).

Enforces the catalog contract: schema version, size budget
(<= 150 KB target, 256 KB hard cap), 500..900 audited
packages, no duplicate packages, <= 8 aliases and <= 2
rebrands per package, 2-char aliases only from the binding
shortAliasAllowlist (<= 8 entries), domain terms only from
the checked-in controlled vocabulary, rebrand terms only
true former names from the FORMER_NAMES allowlist below
(current brand names are redundant exact-label matches and
must not bypass the vocabulary; AN-F1 N2), (anti-circularity:
catalog terms come from the domain taxonomy or official
former names, never from eval queries), weights in (0, 1].
Garbage-collision measurement itself lives in the JVM eval
gate (core-512 C1/C2/C3 over the full loaded catalog).
AN-PR1a (E6 window §1.4): package names are strict (at least
two parts; each part starts with a letter; only letters,
digits, "_") and two IDs differing only in case are an error
naming both. An optional argv[1] catalog path exists so tests
can feed broken samples.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
CATALOG = ROOT / "app/src/dikciz/assets/search/app-aliases.json"
PACKAGE_RE = re.compile(r"^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$")
# True former names only (AN-F1 N2). Adding a rebrand term
# requires adding it here with its former-name justification
# in the same change; current names (wechat, wise, element,
# signal, play store, google news, google meet) were
# removed 2026-12-22.
FORMER_NAMES = {"bard", "google mail", "hbo max", "twitter"}
MAX_RAW_BYTES = 256 * 1024
TARGET_RAW_BYTES = 150 * 1024


def main() -> int:
    catalog_path = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else CATALOG
    raw = catalog_path.read_bytes()
    errors = []
    if len(raw) > MAX_RAW_BYTES:
        errors.append(f"catalog {len(raw)} B > hard cap {MAX_RAW_BYTES} B")
    catalog = json.loads(raw)
    if catalog.get("schemaVersion") != 1:
        errors.append("schemaVersion must be 1")
    allowlist = catalog.get("shortAliasAllowlist", [])
    if len(allowlist) > 8:
        errors.append("shortAliasAllowlist longer than 8")
    if set(allowlist) != {"ai", "pw", "tv", "qr"}:
        errors.append(f"shortAliasAllowlist drifted: {allowlist}")
    vocab = catalog.get("controlledVocabulary", [])
    if not 80 <= len(vocab) <= 140:
        errors.append(f"controlledVocabulary size {len(vocab)}")
    vocab_set = set(vocab)
    entries = catalog.get("entries", [])
    if not 500 <= len(entries) <= 900:
        errors.append(f"entry count {len(entries)} outside 500..900")
    seen_packages = set()
    seen_lower = {}
    for entry in entries:
        pkg = entry.get("packageName", "")
        if not PACKAGE_RE.match(pkg):
            errors.append(f"bad packageName {pkg!r}")
        if pkg in seen_packages:
            errors.append(f"duplicate packageName {pkg}")
        seen_packages.add(pkg)
        lower = pkg.lower()
        if lower in seen_lower and seen_lower[lower] != pkg:
            errors.append(
                f"packageNames differ only in case: "
                f"{seen_lower[lower]} and {pkg}")
        seen_lower.setdefault(lower, pkg)
        aliases = entry.get("aliases", [])
        if not 1 <= len(aliases) <= 8:
            errors.append(f"{pkg}: {len(aliases)} aliases")
        rebrands = 0
        terms = set()
        for alias in aliases:
            term = alias.get("term", "")
            kind = alias.get("kind", "domain")
            weight = alias.get("weight", 1.0)
            if term in terms:
                errors.append(f"{pkg}: duplicate term {term!r}")
            terms.add(term)
            if not 2 <= len(term) <= 24 or len(term.split()) > 3:
                errors.append(f"{pkg}: bad term {term!r}")
            if len(term) == 2 and term not in allowlist:
                errors.append(f"{pkg}: unallowlisted short alias {term!r}")
            if kind == "domain" and term not in vocab_set:
                errors.append(f"{pkg}: domain term outside vocabulary {term!r}")
            if kind == "rebrand":
                rebrands += 1
                if term not in FORMER_NAMES:
                    errors.append(
                        f"{pkg}: rebrand term {term!r} is not a "
                        "known former name (FORMER_NAMES)"
                    )
            elif kind != "domain":
                errors.append(f"{pkg}: unknown kind {kind!r}")
            if not 0.0 < weight <= 1.0:
                errors.append(f"{pkg}: weight {weight} outside (0, 1]")
        if rebrands > 2:
            errors.append(f"{pkg}: {rebrands} rebrands > 2")
    if errors:
        for error in errors[:50]:
            print(f"FAIL {error}")
        print(f"check-app-aliases: {len(errors)} errors")
        return 1
    print(
        f"check-app-aliases OK: {len(entries)} packages, "
        f"{len(vocab)} vocab terms, {len(raw)} B raw "
        f"(target <= {TARGET_RAW_BYTES} B)"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
