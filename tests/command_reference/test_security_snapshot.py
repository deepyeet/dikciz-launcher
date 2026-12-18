"""Security contracts: registry completeness, denial matrix, snapshots.

Updated for the 0.53 cleanup: custom apps are gone, so the denial
matrix is widget-only (no customAppAllowed cell field), and the
catalogue is 190 tools / 344 registry cells.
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

INTENT_VIEW_PREDICATE = (
    "intentType=activity|action=android.intent.action.VIEW"
)


def test_registry_covers_every_documented_command_type():
    docs = (ROOT / "docs/command-reference.md").read_text()
    documented = set(re.findall(r"Ordinary command: `(\w+)`", docs))
    assert len(documented) == 190
    assert documented == set(BY_TYPE)
    assert len(CELLS) == 344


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
            and cell["predicate"] != INTENT_VIEW_PREDICATE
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
        "capabilities": ("CAPABILITIES", "commandCapabilities"),
        "stateSnapshot": ("DATA_READ.state", "commandDataRead.state"),
        "stateDiff": ("DATA_READ.state", "commandDataRead.state"),
        "configDiff": ("CONFIG", "commandConfigDiff"),
        "undoList": ("CONFIG", "commandUndo"),
        "undoPreview": ("CONFIG", "commandUndo"),
        "undoApply": ("CONFIG", "commandUndo"),
        "activityConfigure": ("AUDIT", "commandAudit"),
    }
    for type_, (bucket, grant) in foundations.items():
        cells = BY_TYPE[type_]
        assert len(cells) == 1, type_
        assert cells[0]["bucket"] == bucket, cells[0]
        assert cells[0]["scriptGrant"] == grant, cells[0]
        assert not cells[0]["widgetAllowed"], cells[0]
    dedicated = {
        "verifiedAction": ("WRAPPER", "commandVerifiedAction"),
        "layoutApply": ("LAUNCHER.layoutApply", "commandLayoutApply"),
        "intentCatalogue": (
            "DATA_READ.intentCatalogue",
            "commandDataRead.intentCatalogue",
        ),
        "agentCardPost": ("AGENT_CARDS", "commandAgentCards"),
        "agentCardsList": ("AGENT_CARDS", "commandAgentCards"),
        "agentCardManage": ("AGENT_CARDS", "commandAgentCards"),
        "agentCardsPolicy": (
            "AGENT_CARDS.policy",
            "commandAgentCardsPolicy",
        ),
    }
    for type_, (bucket, grant) in dedicated.items():
        cells = BY_TYPE[type_]
        assert cells, type_
        for cell in cells:
            assert cell["bucket"] == bucket, cell
            assert cell["scriptGrant"] == grant, cell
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
    assert all(
        c["scriptGrant"] == "commandWrapper"
        for c in BY_TYPE["contentBatch"]
    )
    assert all(c["scriptGrant"] for c in BY_TYPE["contentWrite"])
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


def test_script_grants_exist_as_policy_capabilities():
    automation = (
        ROOT
        / "app/src/dikciz/kotlin/org/fossify/home/dikciz"
        / "DikcizAutomation.kt"
    ).read_text()
    persisted = set(
        re.findall(r'\("([a-zA-Z][a-zA-Z0-9.]*)"\)', automation)
    )
    for cell in CELLS:
        if cell["scriptGrant"]:
            assert cell["scriptGrant"] in persisted, cell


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
    new["events"]["types"]["newEvent"] = "Time"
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
