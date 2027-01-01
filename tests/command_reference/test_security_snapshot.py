"""Security contracts: registry completeness, denial matrix, snapshots.

Updated for the 0.97 cleanup: the Scripts runtime is gone, so the
denial matrix is widget-only (no scriptGrant cell field). The
catalogue is 195 captured tools / 350 captured registry cells
(F5: complete expected delta to 196 tools / 351 cells in
expected-discovery-delta-v1.json + EXPECTED-DISCOVERY-DELTA.md;
0.105.0 added
frecency_tasker_persist; 0.104.0 added frecency_batch)
Tasker write tools); FT-7 (0.103.0) corrected the stale counts.
"""

import copy
import importlib.util
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "security_snapshot", ROOT / "scripts/generate-security-snapshot.py"
)
SNAPSHOT = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(SNAPSHOT)

CELLS = SNAPSHOT.registry_cells()
# Placed-widget projection carve-outs. appInventory/deviceTelemetry
# are launcher-widget data; notificationsImportant and the
# dataProjection kinds additionally require per-widget owner
# consent captured on the phone, plus enrolment/permission for
# agenda/contacts. Bucket-exact: DATA_READ.usage stays denied.
WIDGET_DATA_CARVE_OUT = {
    "DATA_READ.appInventory",
    "DATA_READ.deviceTelemetry",
    "DATA_READ.notificationsImportant",
    "DATA_READ.projectionAgenda",
    "DATA_READ.projectionContacts",
    "DATA_READ.projectionFrecency",
    "DATA_READ.projectionNotifications",
    "DATA_READ.projectionDevice",
    "DATA_READ.projectionClock",
    "DATA_READ.projectionWeather",
    "DATA_READ.projectionMuse",
}
BY_TYPE = {}
for cell in CELLS:
    BY_TYPE.setdefault(cell["type"], []).append(cell)

# Widget-allowed intent cells: exact VIEW and exact SHOW_ALARMS
# activity intents with no data (SHOW_ALARMS added in 0.95.0).
INTENT_WIDGET_PREDICATES = {
    "intentType=activity|action=android.intent.action.VIEW",
    "intentType=activity|action=android.intent.action.SHOW_ALARMS",
}


def test_registry_covers_every_documented_command_type():
    docs = (ROOT / "docs/command-reference.md").read_text()
    documented = set(re.findall(r"Ordinary command: `(\w+)`", docs))
    # PA4: discovery changes in code but not yet captured from a
    # phone are listed in the expected-delta file; the captured
    # reference is never hand-edited. The delta empties at the
    # post-install capture.
    delta = json.loads(
        (ROOT / "app/src/testDikcizDebug/resources"
         / "expected-discovery-delta-v1.json").read_text())
    expected_types = set(delta["commandTypes"])
    assert not (documented & expected_types), (
        "delta types already captured; empty the delta list")
    assert len(documented) == delta["capture"]["tools"] == 195
    assert documented | expected_types == set(BY_TYPE)
    assert len(CELLS) == delta["expected"]["registryCells"] == 356
    assert delta["capture"]["registryCells"] == 350
    assert delta["expected"]["tools"] == 196
    # F5: every difference has a unit + discovery-change
    # line, and every unit line has a difference. List A
    # is capture-visible; List B answer-only.
    listed = (
        set(delta["tools"]) | set(delta["commandTypes"])
        | set(delta["fields"]) | set(delta["answerOnly"])
        | {"description:" + tool
           for tool in delta["descriptions"]}
    )
    assert listed == set(delta["units"]), (
        listed ^ set(delta["units"]))
    for entry in delta["units"].values():
        assert entry["unit"]
        assert entry["discoveryChange"]
    expected_doc = (ROOT / "EXPECTED-DISCOVERY-DELTA.md").read_text()
    for name in (
        delta["tools"] + delta["fields"]
        + delta["descriptions"] + delta["answerOnly"]
    ):
        assert name in expected_doc, name
    # Tools/fields/descriptions asserted against the
    # registration sources (MCP + native definitions), so
    # a typo fails here instead of at capture.
    source_dir = (
        ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz")
    mcp = (source_dir / "DikcizMcpControlPlane.kt").read_text()
    sources = mcp + "".join(
        (source_dir / name).read_text()
        for name in (
            "DikcizBackups.kt", "DikcizBridgeCommands.kt",
            "DikcizCompactSnapshot.kt",
            "DikcizAutomationControlPlane.kt",
            "SettingsRegistry.kt", "DikcizDragController.kt",
            "DikcizTaskerProxy.kt",
            "DikcizSettingsCommands.kt",
            # DW-1: launcherCatalogue answer (widgetTypes) is
            # built in the home command handlers.
            "DikcizHomeCommandHandlers.kt",
        )
    )
    for tool in delta["tools"] + delta["descriptions"]:
        assert f'"{tool}"' in sources, tool
    for field in delta["fields"]:
        tool, _, rest = field.partition(".")
        if not rest:
            tool, _, rest = field.partition(" ")
        assert tool in sources, field
        token = rest.split()[-1]
        assert token in sources, field
    for answer in delta["answerOnly"]:
        token = answer.split()[-1].strip("<>:")
        assert token.split(":")[0] in sources, answer
    # Both snapshot schemas expose compact/sinceFingerprint.
    assert mcp.count("compactArgument()") >= 3
    assert mcp.count("sinceFingerprintArgument()") >= 3


def test_partition_disjoint():
    ids = [(c["type"], c["predicate"]) for c in CELLS]
    assert len(ids) == len(set(ids))


def test_denial_matrix_widget():
    sensitive = {
        "SHELL", "TOKENS", "CONFIG", "LAUNCHER", "POLICY",
        "LAUNCHER.chrome", "CONTROL_KEEPALIVE", "BACKUP",
        "AUDIT", "AUTOMATION", "INTENT", "CAPABILITIES",
        "DEVICE_CONTROL",
    }
    for cell in CELLS:
        data_denied = (
            cell["bucket"].startswith("DATA_")
            and cell["bucket"] not in WIDGET_DATA_CARVE_OUT
        )
        intent_denied = (
            cell["bucket"] == "INTENT"
            and cell["predicate"] not in INTENT_WIDGET_PREDICATES
        )
        if (
            cell["bucket"] in sensitive - {"INTENT"}
            or intent_denied
            or data_denied
        ):
            assert not cell["widgetAllowed"], cell
    projections = [
        c for c in CELLS if c["bucket"] in WIDGET_DATA_CARVE_OUT
    ]
    assert projections
    assert all(c["widgetAllowed"] for c in projections)
    usage = [c for c in CELLS if c["bucket"] == "DATA_READ.usage"]
    assert usage
    assert all(not c["widgetAllowed"] for c in usage)
    activation = [
        c for c in BY_TYPE["resourceControl"]
        if c["predicate"] == "target=activation"
    ]
    assert len(activation) == 1
    assert not activation[0]["widgetAllowed"]
    assert not activation[0]["safeModeAllowed"]
    foundations = {
        "capabilities": "CAPABILITIES",
        "stateSnapshot": "DATA_READ.state",
        "stateDiff": "DATA_READ.state",
        "configDiff": "CONFIG",
        "undoList": "CONFIG",
        "undoPreview": "CONFIG",
        "undoApply": "CONFIG",
        "activityConfigure": "AUDIT",
    }
    for type_, bucket in foundations.items():
        cells = BY_TYPE[type_]
        assert len(cells) == 1, type_
        assert cells[0]["bucket"] == bucket, cells[0]
        assert not cells[0]["widgetAllowed"], cells[0]
    dedicated = {
        "verifiedAction": "WRAPPER",
        "layoutApply": "LAUNCHER.layoutApply",
        "intentCatalogue": "DATA_READ.intentCatalogue",
        "agentCardPost": "AGENT_CARDS",
        "agentCardsList": "AGENT_CARDS",
        "agentCardManage": "AGENT_CARDS",
        "agentCardsPolicy": "AGENT_CARDS.policy",
    }
    for type_, bucket in dedicated.items():
        cells = BY_TYPE[type_]
        assert cells, type_
        for cell in cells:
            assert cell["bucket"] == bucket, cell
            assert not cell["widgetAllowed"], cell
            assert not cell["safeModeAllowed"], cell


def test_denial_matrix_nested_wrappers():
    for wrapper in ("jobStart", "automationDispatch", "contentBatch"):
        for cell in BY_TYPE[wrapper]:
            assert (
                not cell["widgetAllowed"]
                or wrapper == "automationDispatch"
            ), cell
    for inner in ("shell", "remoteTokens", "configReplace"):
        for cell in BY_TYPE[inner]:
            assert not cell["widgetAllowed"], cell
    assert {
        c["predicate"].split("resource=")[1]
        for c in BY_TYPE["contentWrite"]
    } == {
        "rawContacts", "contactData",
        "calendarEvents", "calendarReminders",
    }
    assert {
        c["predicate"].split("resource=")[1]
        for c in BY_TYPE["contentQuery"]
    } == {
        "contacts", "phones", "emails", "rawContacts",
        "contactData", "calendars", "calendarEvents",
        "calendarInstances", "calendarReminders",
    }


def test_no_widening_against_snapshot():
    old = json.loads(
        (ROOT / "tests/security/snapshot.json").read_text()
    )
    assert SNAPSHOT.widening(old, SNAPSHOT.build()) == []


def test_snapshot_matches_current_surface():
    old = json.loads(
        (ROOT / "tests/security/snapshot.json").read_text()
    )
    assert old == SNAPSHOT.build()


def test_widening_covers_new_cells_components_enums_and_bounds():
    snap = SNAPSHOT.build()
    assert SNAPSHOT.widening(snap, copy.deepcopy(snap)) == []
    new = copy.deepcopy(snap)
    new["cells"].append(
        dict(new["cells"][0], predicate="target=newcell")
    )
    assert any("new cell" in p for p in SNAPSHOT.widening(snap, new))
    new = copy.deepcopy(snap)
    new["cells"][0]["resultFilterClass"] = "simNumbers"
    assert any(
        "resultFilterClass" in p
        for p in SNAPSHOT.widening(snap, new)
    )
    new = copy.deepcopy(snap)
    new["manifests"]["dikciz"]["components"].append({
        "tag": "activity", "name": ".New", "exported": "true",
        "permission": None, "authorities": None, "removed": False,
    })
    assert any(
        "new component" in p for p in SNAPSHOT.widening(snap, new)
    )
    # A new tools:node="remove" suppression narrows, never widens;
    # dropping an existing suppression widens.
    new = copy.deepcopy(snap)
    new["manifests"]["dikciz"]["components"].append({
        "tag": "activity", "name": ".Suppressed", "exported": None,
        "permission": None, "authorities": None, "removed": True,
    })
    assert SNAPSHOT.widening(snap, new) == []
    new = copy.deepcopy(snap)
    suppressed = [
        c for c in new["manifests"]["dikciz"]["components"]
        if c.get("removed")
    ]
    assert suppressed
    suppressed[0]["removed"] = False
    assert any(
        "suppression removed" in p
        for p in SNAPSHOT.widening(snap, new)
    )
    new = copy.deepcopy(snap)
    for schema in new["schemas"].values():
        for spec in schema.get("properties", {}).values():
            if isinstance(spec, dict) and "maximum" in spec:
                spec["maximum"] += 1
                break
        else:
            continue
        break
    assert any(
        "maximum widened" in p for p in SNAPSHOT.widening(snap, new)
    )
    new = copy.deepcopy(snap)
    new["events"]["types"].append("newEvent")
    assert any(
        "new event" in p for p in SNAPSHOT.widening(snap, new)
    )
    new = copy.deepcopy(snap)
    new["explicitGrants"]["resourceControl"].append(
        "command.resourceControl.target.newthing"
    )
    assert any(
        "explicit grants" in p for p in SNAPSHOT.widening(snap, new)
    )


def test_permission_suppression_narrows_and_unsuppression_widens():
    # FT-6: tools:node="remove" on <uses-permission> partitions
    # into removedPermissions, mirroring removed components.
    dikciz = SNAPSHOT.manifest_surface(
        ROOT / "app/src/dikciz/AndroidManifest.xml"
    )
    assert "org.fossify.android.permission.WRITE_GLOBAL_SETTINGS" \
        in dikciz["removedPermissions"]
    assert "org.fossify.android.permission.WRITE_GLOBAL_SETTINGS" \
        not in dikciz["permissions"]
    assert "android.permission.SCHEDULE_EXACT_ALARM" \
        not in dikciz["permissions"]
    assert "android.permission.SCHEDULE_EXACT_ALARM" \
        not in dikciz["removedPermissions"]
    assert "android.permission.REQUEST_DELETE_PACKAGES" \
        in dikciz["permissions"]
    assert "moe.shizuku.manager.permission.API_V23" \
        in dikciz["permissions"]
    # The base manifest's pre-existing USE_FINGERPRINT
    # suppression partitions the same way.
    main = SNAPSHOT.manifest_surface(
        ROOT / "app/src/main/AndroidManifest.xml"
    )
    assert main["removedPermissions"] == [
        "android.permission.USE_FINGERPRINT"
    ]
    assert "android.permission.USE_FINGERPRINT" \
        not in main["permissions"]

    snap = SNAPSHOT.build()
    # Adding a suppression narrows, never widens.
    new = copy.deepcopy(snap)
    new["manifests"]["dikciz"]["removedPermissions"].append(
        "example.permission.SUPPRESSED"
    )
    assert SNAPSHOT.widening(snap, new) == []
    # Dropping an existing suppression widens.
    new = copy.deepcopy(snap)
    assert new["manifests"]["dikciz"]["removedPermissions"]
    new["manifests"]["dikciz"]["removedPermissions"] = []
    assert any(
        "permission suppression removed" in p
        for p in SNAPSHOT.widening(snap, new)
    )
    # A pre-FT-6 snapshot without removedPermissions reads as an
    # empty suppression set: gaining suppressions is narrowing.
    old = copy.deepcopy(snap)
    for surface in old["manifests"].values():
        surface.pop("removedPermissions", None)
    assert SNAPSHOT.widening(old, snap) == []


def test_bundled_widget_ids_match_assets_and_activation_list():
    assets = sorted(
        p.name
        for p in (
            ROOT / "app/src/dikciz/assets/widget-library"
        ).iterdir()
        if p.is_dir() and not p.name.startswith("_")
    )
    activation = (
        ROOT
        / "app/src/dikciz/kotlin/org/fossify/home/dikciz"
        / "DikcizActivationPins.kt"
    ).read_text()
    for package_id in assets:
        assert f'"{package_id}"' in activation


def test_appearance_document_keys_pinned_and_fake_key_widens():
    # D3: the snapshot cannot see keys inside a free-form
    # document scope unless they are pinned. Every mode/drawer
    # document key (and drawer.organization key) is pinned from
    # the codecs; adding a fake key must read as a widening.
    keys = SNAPSHOT.build()["appearanceDocumentKeys"]
    assert keys["mode"] == [
        "haptics", "iconShape", "iconSize", "labelLines", "mode",
        "reduceMotion", "themedIcons",
    ]
    assert keys["drawer"] == [
        "backBehavior", "layout", "openKeyboard", "organization",
        "searchHidden", "showSuggestions",
    ]
    assert keys["drawer.organization"] == [
        "browseMode", "categoryOrder", "categoryPresentation",
        "gestureFilterMode", "sectionCollapseMode",
        "withinCategorySort",
    ]
    snap = SNAPSHOT.build()
    for scope in keys:
        fake = copy.deepcopy(snap)
        fake["appearanceDocumentKeys"][scope].append("fakeNewKey")
        problems = SNAPSHOT.widening(snap, fake)
        assert any(
            "appearance document keys widened" in problem
            and "fakeNewKey" in problem
            for problem in problems
        ), (scope, problems)
