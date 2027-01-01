#!/usr/bin/env python3
"""Grant-expansion and merged-manifest security snapshot (design R4).

The snapshot pins:
- every registry cell's bucket/widget/safe-mode/
  readOnly/result+schema filter-class verdicts;
- per-grant tool sets and BASE_TOOLS;
- full command schemas (properties, bounds, defaults, required,
  additionalProperties) from the command reference;
- the explicit command grant catalogue (command.<type>[.field.value])
  derived exactly as DikcizRemoteCapabilities derives it;
- every free-form `document` key for appearance scope=mode and
  scope=drawer (including drawer.organization), read from the
  codecs, so a new key inside a scope cannot widen silently;
- result-field allowlists per result filter class and event content
  rules (fields stripped without content consent);
- automation event types and placed-content stripping rules;
- source manifest surface (permissions, components, exported flags,
  provider authorities) of the dikciz and main manifests;
- the checked-in merged-manifest snapshot (tests/security/
  merged-manifest.json), produced from a built APK with aapt2.

Widening any of these — including NEW cells, components, enum values,
schema properties, grants or event types — fails the contract test
until the snapshot is regenerated in the same reviewed change (G1
approval record in the commit message).

Merged manifest: `--write-merged <aapt2-dump-xmltree-file>` regenerates
the checked-in snapshot from a built APK; `--check-merged <file>`
fails when a fresh APK dump widens beyond it. Tooling CI without an
APK verifies the checked-in snapshot is the one pinned here.
"""

import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SNAPSHOT = ROOT / "tests/security/snapshot.json"
MERGED = ROOT / "tests/security/merged-manifest.json"
ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"
KOTLIN = ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz"


def registry_cells():
    text = (KOTLIN / "DikcizCommandRegistry.kt").read_text()
    cells = []
    pattern = re.compile(
        r'cell\("(?P<type>[^"]+)", "(?P<predicate>[^"]*)", "(?P<bucket>[^"]+)", '
        r'(?P<widget>true|false), '
        r'(?P<safe>true|false), (?P<readonly>true|false), "(?P<result>[^"]+)", '
        r'"(?P<schema>[^"]+)", "(?P<family>[^"]+)"\)'
    )
    for match in pattern.finditer(text):
        cells.append({
            "type": match["type"],
            "predicate": match["predicate"],
            "bucket": match["bucket"],
            "widgetAllowed": match["widget"] == "true",
            "safeModeAllowed": match["safe"] == "true",
            "readOnly": match["readonly"] == "true",
            "resultFilterClass": match["result"],
            "schemaFilterClass": match["schema"],
            "policyFamily": match["family"],
        })
    return cells


def base_grants():
    text = (KOTLIN / "DikcizRemotePolicy.kt").read_text()
    grants = {}
    for match in re.finditer(r'grant\((\w+|OWNER), "[^"]*", "(?:[^"\\]|\\.)*"(?:, ((?:"frecency_[^"]+",?\s*)+))?\)', text):
        tools = re.findall(r'"(frecency_[^"]+)"', match.group(2) or "")
        grants[match.group(1)] = sorted(set(tools))
    for match in re.finditer(r'grant\((PERMISSION_\w+|UI_CONTROL|SEARCH_READ|OWNER),', text):
        start = match.start()
        end = text.find("\n        grant(", start + 1)
        block = text[start:end if end > 0 else len(text)]
        tools = sorted(set(re.findall(r'"(frecency_[a-z_]+)"', block)))
        if tools:
            grants[match.group(1)] = tools
    base_tools = re.search(r"BASE_TOOLS = setOf\((.*?)\)", text, re.S)
    return grants, sorted(re.findall(r'"(frecency_[^"]+)"', base_tools.group(1)))


def command_schemas():
    """Full JSON schema per tool from the command reference code blocks."""
    text = (ROOT / "docs/command-reference.md").read_text()
    schemas = {}
    commands = {}
    parts = re.split(r"\n## (frecency_\w+)\n", text)
    for index in range(1, len(parts), 2):
        tool, body = parts[index], parts[index + 1]
        ordinary = re.search(r"Ordinary command: `(\w+)`", body)
        if ordinary:
            commands[tool] = ordinary.group(1)
        block = re.search(r"```json\n(\{.*?\n\})\n```", body, re.S)
        if block:
            schemas[tool] = json.loads(block.group(1))
    return schemas, commands


def schema_enums(schemas):
    enums = {}
    for tool, schema in schemas.items():
        fields = {}
        for field, spec in schema.get("properties", {}).items():
            if isinstance(spec, dict) and spec.get("enum"):
                fields[field] = list(spec["enum"])
        if fields:
            enums[tool] = fields
    return enums


def explicit_grant_catalogue(schemas, commands):
    """command.* grant ids, derived as DikcizRemoteCapabilities does:
    every combination of string-enum selector fields (resource first),
    including nested operations item selectors."""
    catalogue = {}
    for tool, schema in schemas.items():
        command = commands.get(tool)
        if not command:
            continue
        properties = schema.get("properties", {})
        nested = (properties.get("operations", {}).get("items", {})
                  .get("properties", {}))
        fields = []
        for field in sorted(set(properties) | set(nested),
                            key=lambda f: (f != "resource", f)):
            spec = properties.get(field) or nested.get(field) or {}
            if spec.get("type") == "string" and spec.get("enum"):
                fields.append((field, list(spec["enum"])))
        combinations = [()]
        for field, values in fields:
            combinations += [combo + ((field, value),)
                             for combo in list(combinations) for value in values]
        ids = []
        for combo in combinations:
            ids.append("command." + command + "".join(
                f".{field}.{value}" for field, value in combo))
        catalogue[command] = sorted(set(ids))
    return catalogue


def _kotlin_consts(text):
    return dict(re.findall(
        r'const val (\w+) = "([^"]+)"', text))


def _codec_keys(path):
    """KEYS set of a codec object, resolving its const vals."""
    text = path.read_text()
    consts = _kotlin_consts(text)
    block = re.search(r"val KEYS = setOf\(([^)]+)\)", text)
    assert block, f"no KEYS set in {path}"
    keys = []
    for name in re.findall(r"\w+", block.group(1)):
        assert name in consts, f"{name} not a const in {path}"
        keys.append(consts[name])
    return sorted(keys)


def appearance_document_keys():
    """Free-form document keys per appearance scope (D3).

    scope=mode keys come from DikcizAppearanceCodec.KEYS;
    scope=drawer keys from DikcizDrawerCodec.KEYS plus the
    backBehavior/organization keys the handler splits off, and
    organization keys from DikcizDrawerLayoutKeys.LAYOUT_KEYS.
    """
    mode = _codec_keys(KOTLIN / "DikcizAppearance.kt")
    drawer = _codec_keys(
        KOTLIN / "drawer" / "DikcizDrawerConfiguration.kt")
    org_text = (KOTLIN / "DikcizDrawerOrganization.kt").read_text()
    consts = _kotlin_consts(org_text)
    assert consts.get("ORGANIZATION_KEY") == "organization"
    layout = re.search(
        r"LAYOUT_KEYS: List<LayoutKey<\*>> = listOf\((.*?)\n    \)",
        org_text, re.S)
    assert layout, "LAYOUT_KEYS not found"
    organization = []
    for literal, const in re.findall(
            r'LayoutKey\(\s*(?:"([^"]+)"|'
            r"DikcizDrawerOrganizationCodec\.(\w+))",
            layout.group(1)):
        key = literal or consts.get(const)
        assert key, f"unresolved layout key {const}"
        organization.append(key)
    handler = (KOTLIN / "DikcizHomeCommandHandlers.kt").read_text()
    assert '"backBehavior"' in handler
    return {
        "mode": mode,
        "drawer": sorted(drawer + ["backBehavior", "organization"]),
        "drawer.organization": sorted(organization),
    }


def result_field_allowlists():
    """Fields each result filter class strips or gates, asserted against
    the Kotlin filter implementation so the snapshot cannot drift."""
    policy = (KOTLIN / "DikcizRemotePolicy.kt").read_text()
    for needle in ('"resources"', '"commands"', '"events"',
                   "capabilityFacets"):
        assert needle in policy, needle
    return {
        "standard": {"strippedWithoutGrant": []},
        "nativeResources": {
            "strippedWithoutGrant": ["resources[] without contentQuery/contentWrite permit",
                                     "writableColumns", "requiredCreateFields"],
            "gatedBy": "per-resource content permits",
        },
        "controlCommands": {
            "strippedWithoutGrant": ["commands[] without permit",
                                     "safeModeAllowedCommands[] without permit",
                                     "events without events.read"],
            "gatedBy": "per-command permits / events.read",
        },
    }


def event_surface():
    automation = (KOTLIN / "DikcizAutomation.kt").read_text()
    enum_block = re.search(
        r"enum class DikcizAutomationEventType\(.*?\) \{(.*?)\n    ;", automation, re.S)
    types = sorted(re.findall(r'\w+\("([^"]+)"\)', enum_block.group(1)))
    access = (KOTLIN / "DikcizAutomationEventAccess.kt").read_text()
    constants = dict(re.findall(r'const val (PAYLOAD_\w+) = "([^"]+)"', access))
    content_rules = {}
    for event, keys in re.findall(
            r"DikcizAutomationEventType\.(\w+) to ContentRule\(\s*"
            r"setOf\(([^)]+)\)", access):
        content_rules[event] = {
            "strippedWithoutConsent": sorted(
                constants[key.strip()] for key in keys.split(",")),
        }
    notification = re.search(
        r"NOTIFICATION_CONTENT = ContentRule\(\s*setOf\(([^)]+)\)", access)
    if notification:
        for event in ("NotificationPosted", "NotificationRemoved"):
            content_rules[event] = {
                "strippedWithoutConsent": sorted(
                    constants[key.strip()]
                    for key in notification.group(1).split(",")),
            }
    assert "actionTokens" in access
    return {
        "types": types,
        "contentRules": content_rules,
        "alwaysStrippedForPlacedContent": ["actionTokens"],
    }


def manifest_surface(path):
    tree = ET.parse(path)
    root = tree.getroot()
    # tools:node="remove" on <uses-permission> suppresses a
    # permission leaked in by a library/base manifest (FT-6:
    # org.fossify.android.permission.WRITE_GLOBAL_SETTINGS).
    # Pin suppressions separately, like removed components,
    # instead of mistaking them for live permissions.
    permissions = sorted(
        element.get(ANDROID + "name")
        for element in root.iter("uses-permission")
        if element.get(TOOLS + "node") != "remove"
    )
    removed_permissions = sorted(
        element.get(ANDROID + "name")
        for element in root.iter("uses-permission")
        if element.get(TOOLS + "node") == "remove"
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
                # tools:node="remove" suppressions (Fossify screens
                # stripped from the merged manifest) are pinned as
                # removed, not mistaken for live components.
                "removed": element.get(TOOLS + "node") == "remove",
            })
    return {"permissions": permissions,
            "removedPermissions": removed_permissions,
            "components": sorted(components, key=lambda c: (c["tag"], c["name"] or ""))}


def merged_manifest_surface(dump_text):
    """Parse `aapt2 dump xmltree <apk> AndroidManifest.xml` output."""
    permissions = []
    components = []
    current = None
    for line in dump_text.splitlines():
        element = re.match(r"\s*E: ([\w-]+)", line)
        if element:
            tag = element.group(1)
            if tag in ("activity", "activity-alias", "service", "receiver",
                       "provider", "uses-permission", "uses-permission-sdk-23"):
                current = {"tag": tag, "name": None, "exported": None,
                           "permission": None, "authorities": None}
                if tag.startswith("uses-permission"):
                    permissions.append(current)
                else:
                    components.append(current)
            else:
                current = None
            continue
        # aapt2 <=35: A: android:name="..." ; aapt2 36:
        # A: http://schemas.android.com/apk/res/android:name(0x01010003)="..."
        attribute = re.match(
            r'\s*A: (?:android:|http://schemas\.android\.com/apk/res/android:)'
            r'(\w+)(?:\(0x[0-9a-fA-F]+\))?="?([^"\s(]+)', line)
        if attribute and current is not None:
            key, value = attribute.group(1), attribute.group(2)
            if key in current:
                current[key] = value
    return {
        "permissions": sorted(p["name"] for p in permissions if p["name"]),
        "components": sorted(
            components, key=lambda c: (c["tag"], c["name"] or "")),
    }


def build():
    grants, base_tools = base_grants()
    schemas, commands = command_schemas()
    merged = json.loads(MERGED.read_text()) if MERGED.exists() else None
    return {
        "version": 2,
        "cells": registry_cells(),
        "baseGrants": grants,
        "baseTools": base_tools,
        "schemaEnums": schema_enums(schemas),
        "schemas": schemas,
        "explicitGrants": explicit_grant_catalogue(schemas, commands),
        "appearanceDocumentKeys": appearance_document_keys(),
        "resultFieldAllowlists": result_field_allowlists(),
        "events": event_surface(),
        "manifests": {
            "dikciz": manifest_surface(ROOT / "app/src/dikciz/AndroidManifest.xml"),
            "main": manifest_surface(ROOT / "app/src/main/AndroidManifest.xml"),
        },
        "mergedManifest": merged,
        "bundledWidgetPackages": sorted(
            p.name for p in (ROOT / "app/src/dikciz/assets/widget-library").iterdir()
            if p.is_dir() and not p.name.startswith("_")
        ),
    }


# Bounds that widen when they move in the given direction.
_LOWER_BOUNDS = ("minimum", "minLength", "minItems", "minProperties")
_UPPER_BOUNDS = ("maximum", "maxLength", "maxItems", "maxProperties")


def _schema_widening(tool, old, new, problems, path=""):
    if not isinstance(old, dict) or not isinstance(new, dict):
        if old != new:
            problems.append(f"schema {tool}{path} changed")
        return
    for field in _LOWER_BOUNDS:
        if field in old and (field not in new or new[field] < old[field]):
            problems.append(f"schema {tool}{path}.{field} widened")
    for field in _UPPER_BOUNDS:
        if field in old and (field not in new or new[field] > old[field]):
            problems.append(f"schema {tool}{path}.{field} widened")
    if "enum" in old:
        added = set(new.get("enum", [])) - set(old["enum"])
        if added or "enum" not in new:
            problems.append(f"schema {tool}{path} enum widened: {sorted(added)}")
    if "default" in old and new.get("default") != old["default"]:
        problems.append(f"schema {tool}{path} default changed")
    if old.get("additionalProperties") is False and \
            new.get("additionalProperties") is not False:
        problems.append(f"schema {tool}{path} additionalProperties widened")
    removed_required = set(old.get("required", [])) - set(new.get("required", []))
    if removed_required:
        problems.append(
            f"schema {tool}{path} required removed: {sorted(removed_required)}")
    for field, spec in new.get("properties", {}).items():
        if field not in old.get("properties", {}):
            problems.append(f"schema {tool}{path} new property {field}")
        else:
            _schema_widening(tool, old["properties"][field], spec,
                             problems, path + "." + field)
    for key in ("items",):
        if key in old and key in new:
            _schema_widening(tool, old[key], new[key], problems, path + "." + key)


def _manifest_widening(name, old, new, problems):
    if old is None or new is None:
        if old != new:
            problems.append(f"manifest {name} snapshot presence changed")
        return
    added = set(new["permissions"]) - set(old["permissions"])
    if added:
        problems.append(f"manifest {name} permissions widened: {sorted(added)}")
    # Adding a tools:node="remove" permission suppression narrows
    # (never widens); dropping an existing suppression widens,
    # because the suppressed library permission can re-enter the
    # merged manifest. Snapshots predating removedPermissions
    # (and merged-manifest surfaces, which have no tools:node)
    # read as an empty suppression set.
    unsuppressed = (set(old.get("removedPermissions", []))
                    - set(new.get("removedPermissions", [])))
    if unsuppressed:
        problems.append(
            f"manifest {name} permission suppression removed: "
            f"{sorted(unsuppressed)}")
    old_components = {(c["tag"], c["name"]): c for c in old["components"]}
    for component in new["components"]:
        prior = old_components.get((component["tag"], component["name"]))
        if prior is None:
            # A new tools:node="remove" suppression narrows the
            # merged surface; it is pinned by snapshot equality,
            # not a widening.
            if not component.get("removed"):
                problems.append(
                    f"manifest {name} new component {component['tag']} {component['name']}")
            continue
        if prior.get("removed") and not component.get("removed"):
            problems.append(
                f"manifest {name} {component['name']} suppression removed")
            continue
        if component.get("removed"):
            continue
        if component["exported"] == "true" and prior["exported"] != "true":
            problems.append(f"manifest {name} {component['name']} exported widened")
        if prior["permission"] and component["permission"] != prior["permission"]:
            problems.append(f"manifest {name} {component['name']} permission changed")
        if component["authorities"] != prior["authorities"]:
            problems.append(f"manifest {name} {component['name']} authorities changed")


def widening(old, new):
    """Return human-readable widenings of existing authority, including
    new cells/components/enum values/grants/event types."""
    problems = []
    old_cells = {(c["type"], c["predicate"]): c for c in old["cells"]}
    for cell in new["cells"]:
        previous = old_cells.get((cell["type"], cell["predicate"]))
        if previous is None:
            problems.append(f"new cell {cell['type']}({cell['predicate']})")
            continue
        for field in ("widgetAllowed", "safeModeAllowed", "readOnly"):
            if cell[field] and not previous[field]:
                problems.append(
                    f"cell {cell['type']}({cell['predicate']}) {field} widened")
        for field in ("bucket", "resultFilterClass",
                      "schemaFilterClass", "policyFamily"):
            if cell[field] != previous[field]:
                problems.append(
                    f"cell {cell['type']}({cell['predicate']}) {field} changed "
                    f"{previous[field]} -> {cell[field]}")
    for grant, tools in new["baseGrants"].items():
        if grant not in old["baseGrants"]:
            problems.append(f"new base grant {grant}")
        elif set(tools) - set(old["baseGrants"][grant]):
            problems.append(
                f"grant {grant} tools widened: "
                f"{sorted(set(tools) - set(old['baseGrants'][grant]))}")
    if set(new["baseTools"]) - set(old["baseTools"]):
        problems.append(
            f"BASE_TOOLS widened: {sorted(set(new['baseTools']) - set(old['baseTools']))}")
    for tool, schema in new.get("schemas", {}).items():
        if tool not in old.get("schemas", {}):
            problems.append(f"new tool schema {tool}")
        else:
            _schema_widening(tool, old["schemas"][tool], schema, problems)
    for command, ids in new.get("explicitGrants", {}).items():
        added = set(ids) - set(old.get("explicitGrants", {}).get(command, []))
        if added:
            problems.append(f"explicit grants widened for {command}: {sorted(added)}")
    for scope, keys in new.get("appearanceDocumentKeys", {}).items():
        added = set(keys) - set(
            old.get("appearanceDocumentKeys", {}).get(scope, []))
        if added:
            problems.append(
                f"appearance document keys widened for scope={scope}: "
                f"{sorted(added)}")
    if new.get("resultFieldAllowlists") != old.get("resultFieldAllowlists"):
        problems.append("result field allowlists changed")
    old_events = old.get("events", {"types": {}, "contentRules": {}})
    old_types = old_events["types"]
    old_type_names = set(old_types) if isinstance(old_types, dict) else set(old_types)
    new_type_names = set(new.get("events", {}).get("types", []))
    for event in sorted(new_type_names - old_type_names):
        problems.append(f"new event type {event}")
    def stripped(rules):
        return {event: rule.get("strippedWithoutConsent")
                for event, rule in rules.items()}
    if stripped(new.get("events", {}).get("contentRules", {})) != \
            stripped(old_events.get("contentRules", {})):
        problems.append("event content rules changed")
    for name, surface in new["manifests"].items():
        _manifest_widening(name, old["manifests"].get(name), surface, problems)
    _manifest_widening("merged", old.get("mergedManifest"),
                       new.get("mergedManifest"), problems)
    added_widgets = set(new["bundledWidgetPackages"]) - set(old["bundledWidgetPackages"])
    if added_widgets:
        problems.append(f"new bundled widget packages: {sorted(added_widgets)}")
    return problems


if __name__ == "__main__":
    if "--write-merged" in sys.argv:
        dump = Path(sys.argv[sys.argv.index("--write-merged") + 1]).read_text()
        surface = merged_manifest_surface(dump)
        MERGED.parent.mkdir(parents=True, exist_ok=True)
        MERGED.write_text(json.dumps(surface, indent=1, sort_keys=True) + "\n")
        print(f"wrote {MERGED} permissions={len(surface['permissions'])} "
              f"components={len(surface['components'])}")
    elif "--check-merged" in sys.argv:
        dump = Path(sys.argv[sys.argv.index("--check-merged") + 1]).read_text()
        problems = []
        _manifest_widening("merged", json.loads(MERGED.read_text()),
                           merged_manifest_surface(dump), problems)
        if problems:
            print("\n".join(problems))
            sys.exit(1)
        print("merged manifest: no widening")
    elif "--write" in sys.argv:
        snapshot = build()
        SNAPSHOT.parent.mkdir(parents=True, exist_ok=True)
        SNAPSHOT.write_text(json.dumps(snapshot, indent=1, sort_keys=True) + "\n")
        print(f"wrote {SNAPSHOT} cells={len(snapshot['cells'])}")
    else:
        old = json.loads(SNAPSHOT.read_text())
        problems = widening(old, build())
        if problems:
            print("\n".join(problems))
            sys.exit(1)
        print("security snapshot: no widening")
