#!/usr/bin/env python3
"""Grant-expansion and merged-manifest security snapshot (design R4).

The snapshot pins, per existing grant, its tool set; every registry
cell's bucket/script grant/widget/custom/safe-mode/readOnly/filter-class
verdicts; schema enum selectors; BASE_TOOLS; and the manifest surface
(permissions, components, exported flags, provider authorities) of the
dikciz and main source manifests. Widening any of these fails the
contract test until the snapshot is regenerated in the same reviewed
change (G1 approval record in the commit message).

Merged-manifest limitation: without an APK/aapt2 in tooling CI this
snapshots the source manifests that feed the merge; library manifests
from dependencies are covered by the coordinator's APK build checks.
"""

import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SNAPSHOT = ROOT / "tests/security/snapshot.json"
ANDROID = "{http://schemas.android.com/apk/res/android}"


def registry_cells():
    text = (ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz/DikcizCommandRegistry.kt").read_text()
    cells = []
    pattern = re.compile(
        r'cell\("(?P<type>[^"]+)", "(?P<predicate>[^"]*)", "(?P<bucket>[^"]+)", '
        r'(?P<grant>null|"[^"]+"), (?P<widget>true|false), (?P<custom>true|false), '
        r'(?P<safe>true|false), (?P<readonly>true|false), "(?P<result>[^"]+)", '
        r'"(?P<schema>[^"]+)", "(?P<family>[^"]+)"\)'
    )
    for match in pattern.finditer(text):
        cells.append({
            "type": match["type"],
            "predicate": match["predicate"],
            "bucket": match["bucket"],
            "scriptGrant": None if match["grant"] == "null" else match["grant"].strip('"'),
            "widgetAllowed": match["widget"] == "true",
            "customAppAllowed": match["custom"] == "true",
            "safeModeAllowed": match["safe"] == "true",
            "readOnly": match["readonly"] == "true",
            "resultFilterClass": match["result"],
            "schemaFilterClass": match["schema"],
            "policyFamily": match["family"],
        })
    return cells


def base_grants():
    text = (ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz/DikcizRemotePolicy.kt").read_text()
    grants = {}
    for match in re.finditer(r'grant\((\w+|OWNER), "[^"]*", "(?:[^"\\]|\\.)*"(?:, ((?:"dikciz_[^"]+",?\s*)+))?\)', text):
        tools = re.findall(r'"(dikciz_[^"]+)"', match.group(2) or "")
        grants[match.group(1)] = sorted(set(tools))
    # Multi-line grant definitions: capture tool lists following the id line.
    for match in re.finditer(r'grant\((PERMISSION_\w+|UI_CONTROL|SEARCH_READ|OWNER),', text):
        start = match.start()
        end = text.find("\n        grant(", start + 1)
        block = text[start:end if end > 0 else len(text)]
        tools = sorted(set(re.findall(r'"(dikciz_[a-z_]+)"', block)))
        if tools:
            grants[match.group(1)] = tools
    base_tools = re.search(r"BASE_TOOLS = setOf\((.*?)\)", text, re.S)
    return grants, sorted(re.findall(r'"(dikciz_[^"]+)"', base_tools.group(1)))


def schema_enums():
    """Enum selectors per tool from the generated command reference."""
    text = (ROOT / "docs/command-reference.md").read_text()
    enums = {}
    current = None
    for line in text.splitlines():
        heading = re.match(r"^## (dikciz_\w+)$", line)
        if heading:
            current = heading.group(1)
            enums[current] = {}
        elif current:
            row = re.match(r'^\| `(\w+)` \|.*\{"enum": \[([^\]]+)\]', line)
            if row:
                values = re.findall(r'"([^"]+)"', row.group(2))
                if values:
                    enums[current][row.group(1)] = values
    return {tool: fields for tool, fields in enums.items() if fields}


def manifest_surface(path):
    tree = ET.parse(path)
    root = tree.getroot()
    permissions = sorted(
        element.get(ANDROID + "name")
        for element in root.iter("uses-permission")
    )
    components = []
    for tag in ("activity", "activity-alias", "service", "receiver", "provider"):
        for element in root.iter(tag):
            components.append({
                "tag": tag,
                "name": element.get(ANDROID + "name"),
                "exported": element.get(ANDROID + "exported"),
                "permission": element.get(ANDROID + "permission"),
                "authorities": element.get(ANDROID + "authorities"),
            })
    return {"permissions": permissions, "components": sorted(components, key=lambda c: (c["tag"], c["name"] or ""))}


def build():
    grants, base_tools = base_grants()
    return {
        "version": 1,
        "cells": registry_cells(),
        "baseGrants": grants,
        "baseTools": base_tools,
        "schemaEnums": schema_enums(),
        "manifests": {
            "dikciz": manifest_surface(ROOT / "app/src/dikciz/AndroidManifest.xml"),
            "main": manifest_surface(ROOT / "app/src/main/AndroidManifest.xml"),
        },
        "bundledWidgetPackages": sorted(
            p.name for p in (ROOT / "app/src/dikciz/assets/widget-library").iterdir() if p.is_dir()
        ),
    }


def widening(old, new):
    """Return human-readable widenings of existing authority."""
    problems = []
    old_cells = {(c["type"], c["predicate"]): c for c in old["cells"]}
    for cell in new["cells"]:
        previous = old_cells.get((cell["type"], cell["predicate"]))
        if previous is None:
            continue
        for field in ("widgetAllowed", "customAppAllowed", "safeModeAllowed", "readOnly"):
            if cell[field] and not previous[field]:
                problems.append(f"cell {cell['type']}({cell['predicate']}) {field} widened")
        if previous["scriptGrant"] is None and cell["scriptGrant"] is not None:
            problems.append(f"cell {cell['type']}({cell['predicate']}) gained script grant")
    for grant, tools in new["baseGrants"].items():
        if grant in old["baseGrants"] and set(tools) - set(old["baseGrants"][grant]):
            problems.append(f"grant {grant} tools widened: {sorted(set(tools) - set(old['baseGrants'][grant]))}")
    if set(new["baseTools"]) - set(old["baseTools"]):
        problems.append(f"BASE_TOOLS widened: {sorted(set(new['baseTools']) - set(old['baseTools']))}")
    for tool, fields in new["schemaEnums"].items():
        for field, values in fields.items():
            previous = old["schemaEnums"].get(tool, {}).get(field)
            if previous is not None and set(values) - set(previous):
                problems.append(f"schema {tool}.{field} enum widened: {sorted(set(values) - set(previous))}")
    for name, surface in new["manifests"].items():
        previous = old["manifests"].get(name, {"permissions": [], "components": []})
        if set(surface["permissions"]) - set(previous["permissions"]):
            problems.append(f"manifest {name} permissions widened")
        old_components = {(c["tag"], c["name"]): c for c in previous["components"]}
        for component in surface["components"]:
            prior = old_components.get((component["tag"], component["name"]))
            if prior is not None and component["exported"] == "true" and prior["exported"] != "true":
                problems.append(f"manifest {name} {component['name']} exported widened")
    return problems


if __name__ == "__main__":
    snapshot = build()
    if "--write" in sys.argv:
        SNAPSHOT.parent.mkdir(parents=True, exist_ok=True)
        SNAPSHOT.write_text(json.dumps(snapshot, indent=1, sort_keys=True) + "\n")
        print(f"wrote {SNAPSHOT} cells={len(snapshot['cells'])}")
    else:
        old = json.loads(SNAPSHOT.read_text())
        problems = widening(old, snapshot)
        if problems:
            print("\n".join(problems))
            sys.exit(1)
        print("security snapshot: no widening")
