#!/usr/bin/env python3
"""Fail when a private store has no backup fate (P3b-S1).

P3B-D0 found ~25 private stores that no disposition table named.
This check stops that recurring: it collects every store name
the dikciz sources can create --

  * string literals ending in .json or .db (relative paths),
  * File(<...filesDir...>, "name") first segments,
  * *_DIRECTORY / *_DIRECTORY_NAME / *_DIR constants,
  * getSharedPreferences(...) names (literal or same-file
    constant) and *PREFERENCES constants,
  * database helper names (getDatabasePath /
    openOrCreateDatabase arguments),

-- and requires each one to appear in
app/src/testDikcizDebug/resources/private-store-fates-v1.json
with a fate class from E6-ADJUDICATION-WINDOW §2.2
(IN / FULL / HISTORY / NAME / OUT), or in its notStores list
with a reason (bundled assets and the like). A NAME store must
carry one of the fixed manifest IDs. A registry entry that no
longer appears in the sources fails too, unless marked
"future": true (stores ruled on before they exist).

A new private file, preferences name or database therefore
needs a registry entry in the same change; an unlisted one
fails here with file and line instead of being silently
exported or silently dropped by a future backup format.
"""

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCES = ROOT / "app/src/dikciz/kotlin"
REGISTRY = (
    ROOT
    / "app/src/testDikcizDebug/resources/private-store-fates-v1.json"
)

CLASSES = {"IN", "FULL", "HISTORY", "NAME", "OUT"}
# Fixed reEnrolmentManifest IDs (WINDOW §2.2C). Every text in
# the manifest is a constant from this list.
MANIFEST_IDS = {
    "bridges",
    "privileged",
    "dataSurface",
    "policy",
    "searchProviders",
    "lifecycle",
    "gesturePins",
    "ports",
    "tsnet",
    "agentCards",
    "activationPins",
    "accessTokens",
    "taskerConnection",
    "auditRetention",
}

STRING_LITERAL = re.compile(r'"([^"\\]*(?:\\.[^"\\]*)*)"')
CONSTANT = re.compile(
    r'\b(?:const\s+)?val\s+([A-Za-z_][A-Za-z0-9_]*)\s*'
    r'(?::\s*String\s*)?=\s*"([^"$]+)"'
)
FILES_DIR_CHILD = re.compile(
    r'File\([^)]*filesDir[^)]*,\s*"([^"$]+)"'
)
PREFERENCES_CALL = re.compile(
    r'getSharedPreferences\(\s*(?:"([^"]+)"|([A-Z][A-Z0-9_]*))'
)
DATABASE_CALL = re.compile(
    r'(?:getDatabasePath|openOrCreateDatabase)\(\s*'
    r'(?:"([^"]+)"|([A-Z][A-Z0-9_]*))'
)
PATH_LIKE = re.compile(r"[A-Za-z0-9_.\-/]+")


def collect():
    """Map store name -> first (file, line) that names it."""
    found = {}

    def add(name, path, line):
        name = name.strip()
        if not name or name in (".json", ".db"):
            return
        if name.startswith("/") or "$" in name:
            return
        if not PATH_LIKE.fullmatch(name):
            return
        found.setdefault(name, (path, line))

    for source in sorted(SOURCES.rglob("*.kt")):
        text = source.read_text(encoding="utf-8", errors="ignore")
        constants = {}
        for match in CONSTANT.finditer(text):
            constants[match.group(1)] = match.group(2)
        for number, line in enumerate(text.splitlines(), 1):
            for match in STRING_LITERAL.finditer(line):
                literal = match.group(1)
                if literal.endswith((".json", ".db")):
                    add(literal, source, number)
            for match in FILES_DIR_CHILD.finditer(line):
                add(
                    match.group(1).split("/")[0],
                    source,
                    number,
                )
            for match in CONSTANT.finditer(line):
                name, value = match.group(1), match.group(2)
                if (
                    name == "DIRECTORY_NAME"
                    or name.endswith(
                        ("_DIRECTORY_NAME", "_DIRECTORY", "_DIR")
                    )
                ) and not name.startswith(("ERROR_", "KEY_")):
                    if value != "directory":
                        add(value, source, number)
                if name == "FILE_NAME" or name.endswith("_FILE_NAME"):
                    add(value, source, number)
                if name.endswith("PREFERENCES"):
                    add(value, source, number)
            for pattern in (PREFERENCES_CALL, DATABASE_CALL):
                for match in pattern.finditer(line):
                    literal, identifier = match.groups()
                    if literal:
                        add(literal, source, number)
                    elif identifier in constants:
                        add(constants[identifier], source, number)
    return found


def main():
    registry = json.loads(REGISTRY.read_text(encoding="utf-8"))
    stores = registry.get("stores", [])
    not_stores = registry.get("notStores", [])
    problems = []

    registered = {}
    for entry in stores:
        name = entry.get("name")
        if name in registered:
            problems.append(f"duplicate registry entry: {name}")
        registered[name] = entry
        fate = entry.get("class")
        if fate not in CLASSES:
            problems.append(f"{name}: unknown fate class {fate!r}")
        if fate == "NAME" and entry.get("id") not in MANIFEST_IDS:
            problems.append(
                f"{name}: NAME store needs a fixed manifest id, "
                f"got {entry.get('id')!r}"
            )
        if fate != "NAME" and "id" in entry:
            problems.append(f"{name}: only NAME stores carry an id")
    for entry in not_stores:
        name = entry.get("name")
        if name in registered:
            problems.append(f"{name}: in both stores and notStores")
        if not entry.get("reason"):
            problems.append(f"{name}: notStores entry needs a reason")
        registered[name] = entry

    found = collect()
    for name, (path, line) in sorted(found.items()):
        if name not in registered:
            relative = path.relative_to(ROOT)
            problems.append(
                f"{relative}:{line}: store {name!r} has no fate "
                f"in {REGISTRY.relative_to(ROOT)}"
            )
    for name, entry in sorted(registered.items()):
        if name not in found and not entry.get("future"):
            problems.append(
                f"{name}: registered but not found in sources "
                "(stale entry, or mark future: true)"
            )

    if problems:
        print("private-store fate check FAILED:")
        for problem in problems:
            print(f"  {problem}")
        return 1
    print(
        f"private-store fates OK: {len(found)} store names in "
        f"sources, {len(stores)} fates registered, "
        f"{len(not_stores)} not-stores"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
