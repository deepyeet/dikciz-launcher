"""T1a/T1b/T2 security contracts: registry completeness, denial matrix, snapshots."""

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
# Carve-out (coordinator decision): DATA_READ.appInventory and
# DATA_READ.deviceTelemetry are intended widget/custom access — launcher
# widgets need the app list/icons and device status. Bucket-exact, so
# DATA_READ.usage (foreground time, appCatalogue sort=foreground) is denied
# even though other appCatalogue cells are appInventory projections.
WIDGET_DATA_CARVE_OUT = {"DATA_READ.appInventory", "DATA_READ.deviceTelemetry"}
# T7 carve-out: notificationsImportant is a placed-widget projection;
# the handler additionally requires the widget address to be enrolled
# by the owner on the phone and the notification gate/policy to allow
# it. Custom apps stay denied (asserted below via bucket_denied path
# for customAppAllowed only when bucket_denied; see explicit check).
WIDGET_ONLY_CARVE_OUT = {"DATA_READ.notificationsImportant"}
# T8 carve-out: dataProjection kinds are placed-widget projections;
# the handler additionally requires per-widget consent (exact address
# + source hash + fields version) captured by the owner on the phone,
# plus domain enrolment and Android permission for agenda/contacts.
# Custom apps hold no consent and stay denied.
WIDGET_ONLY_CARVE_OUT |= {
    "DATA_READ.projectionAgenda", "DATA_READ.projectionContacts",
    "DATA_READ.projectionFrecency", "DATA_READ.projectionNotifications",
    "DATA_READ.projectionDevice", "DATA_READ.projectionClock",
}
BY_TYPE = {}
for cell in CELLS:
    BY_TYPE.setdefault(cell["type"], []).append(cell)


def test_registry_covers_every_documented_command_type():
    docs = (ROOT / "docs/command-reference.md").read_text()
    documented = set(re.findall(r"Ordinary command: `(\w+)`", docs))
    assert len(documented) == 308  # 302 at 0.47.1 + 6 T8 data surface
    assert documented <= set(BY_TYPE)
    assert set(BY_TYPE) - documented == {"customAppMotion", "customAppLog"}


def test_partition_disjoint():
    ids = [(c["type"], c["predicate"]) for c in CELLS]
    assert len(ids) == len(set(ids))


# Cell-exact INTENT carve-out: only activity VIEW (http/https data
# enforced in the pipeline) is placed-content access.
INTENT_VIEW_PREDICATE = "intentType=activity|action=android.intent.action.VIEW"
OWN_SCOPE_TYPES = {"customAppRead", "customAppState", "customAppSchedule",
                   "customAppAlert", "customAppEvent", "customAppMotion",
                   "customAppLog"}


def test_denial_matrix_widget_and_custom():
    sensitive = {"SHELL", "INSTALL", "TOKENS", "CONFIG", "LAUNCHER", "POLICY",
                 "LAUNCHER.chrome", "CONTROL_KEEPALIVE", "BACKUP",
                 "AUDIT", "CLIPBOARD", "COMMS", "AUTOMATION", "INTENT",
                 "CUSTOM_APPS", "CAPABILITIES", "DEVICE_CONTROL.wake"}
    for cell in CELLS:
        data_denied = cell["bucket"].startswith("DATA_") and cell["bucket"] not in WIDGET_DATA_CARVE_OUT | WIDGET_ONLY_CARVE_OUT
        intent_denied = cell["bucket"] == "INTENT" and cell["predicate"] != INTENT_VIEW_PREDICATE
        bucket_denied = (cell["bucket"] in sensitive - {"INTENT", "CUSTOM_APPS"}
                         or intent_denied or data_denied)
        if bucket_denied or cell["bucket"] == "CUSTOM_APPS":
            # Carved-out appInventory/deviceTelemetry only; every other
            # data cell (usage included) denies widget and custom.
            assert not cell["widgetAllowed"], cell
        if bucket_denied:
            assert not cell["customAppAllowed"], cell
        if cell["bucket"] == "CUSTOM_APPS" and cell["customAppAllowed"]:
            # Own-scope cells are the only CUSTOM_APPS exception.
            assert cell["type"] in OWN_SCOPE_TYPES, cell
    important = [c for c in CELLS if c["bucket"] in WIDGET_ONLY_CARVE_OUT]
    assert important
    assert all(c["widgetAllowed"] and not c["customAppAllowed"] for c in important)
    usage = [c for c in CELLS if c["bucket"] == "DATA_READ.usage"]
    assert usage
    assert all(not c["widgetAllowed"] and not c["customAppAllowed"] for c in usage)
    # Explicit activation is owner-only, never placed content.
    activation = [c for c in BY_TYPE["resourceControl"] if c["predicate"] == "target=activation"]
    assert len(activation) == 1
    assert not activation[0]["widgetAllowed"] and not activation[0]["customAppAllowed"]
    assert not activation[0]["safeModeAllowed"]
    # T1b foundations: every new cell denies widget/custom and names a
    # script grant; capabilities/state/presence/wake grants are new
    # buckets, never widened legacy grants.
    t1b = {
        "capabilities": ("CAPABILITIES", "commandCapabilities"),
        "stateSnapshot": ("DATA_READ.state", "commandDataRead.state"),
        "stateDiff": ("DATA_READ.state", "commandDataRead.state"),
        "configDiff": ("CONFIG", "commandConfigDiff"),
        "undoList": ("CONFIG", "commandUndo"),
        "undoPreview": ("CONFIG", "commandUndo"),
        "undoApply": ("CONFIG", "commandUndo"),
        "activityConfigure": ("AUDIT", "commandAudit"),
        "presenceGet": ("DATA_READ.presence", "commandDataRead.presence"),
        "wake": ("DEVICE_CONTROL.wake", "commandWake"),
        "keepAwake": ("DEVICE_CONTROL.wake", "commandWake"),
        "keepAwakeRelease": ("DEVICE_CONTROL.wake", "commandWake"),
    }
    for type_, (bucket, grant) in t1b.items():
        cells = BY_TYPE[type_]
        assert len(cells) == 1, type_
        assert cells[0]["bucket"] == bucket, cells[0]
        assert cells[0]["scriptGrant"] == grant, cells[0]
        assert not cells[0]["widgetAllowed"] and not cells[0]["customAppAllowed"]
    # T2 + agent cards: new buckets/grants, placed content denied,
    # safe mode denied; layoutApply has its own dedicated script
    # bucket (commandLayoutApply) with per-operation re-checks, so
    # existing commandLauncher scripts gain nothing (G1).
    t2 = {
        "verifiedAction": ("WRAPPER", "commandVerifiedAction"),
        "layoutApply": ("LAUNCHER.layoutApply", "commandLayoutApply"),
        "intentCatalogue": ("DATA_READ.intentCatalogue",
                            "commandDataRead.intentCatalogue"),
        "agentCardPost": ("AGENT_CARDS", "commandAgentCards"),
        "agentCardsList": ("AGENT_CARDS", "commandAgentCards"),
        "agentCardManage": ("AGENT_CARDS", "commandAgentCards"),
        "agentCardsPolicy": ("AGENT_CARDS.policy",
                             "commandAgentCardsPolicy"),
    }
    for type_, (bucket, grant) in t2.items():
        cells = BY_TYPE[type_]
        assert cells, type_
        for cell in cells:
            assert cell["bucket"] == bucket, cell
            assert cell["scriptGrant"] == grant, cell
            assert not cell["widgetAllowed"], cell
            assert not cell["customAppAllowed"], cell
            assert not cell["safeModeAllowed"], cell


def test_denial_matrix_nested_wrappers():
    # jobStart/automationDispatch/contentBatch wrappers never widen the
    # inner cell: widget/custom verdicts on wrappers match inner policy.
    for wrapper in ("jobStart", "automationDispatch", "contentBatch"):
        for cell in BY_TYPE[wrapper]:
            assert not cell["widgetAllowed"] or wrapper == "automationDispatch", cell
    # Inner cells a wrapper could smuggle stay denied for widget/custom.
    for inner in ("shell", "smsSend", "remoteTokens", "configReplace", "apkInstall"):
        for cell in BY_TYPE[inner]:
            assert not cell["widgetAllowed"] and not cell["customAppAllowed"], cell
    # contentBatch is one wrapper cell; inner operations are re-checked
    # as contentWrite cells at execution (N1), each with its data-write
    # grant, and sms is not a writable content resource at all.
    assert all(c["scriptGrant"] == "commandWrapper" for c in BY_TYPE["contentBatch"])
    assert all(c["scriptGrant"] for c in BY_TYPE["contentWrite"])
    assert not [c for c in BY_TYPE["contentWrite"] if "resource=sms" in c["predicate"]]


def test_script_grants_exist_as_policy_capabilities():
    automation = (ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz/DikcizAutomation.kt").read_text()
    persisted = set(re.findall(r'\("([a-zA-Z][a-zA-Z0-9.]*)"\)', automation))
    for cell in CELLS:
        if cell["scriptGrant"]:
            assert cell["scriptGrant"] in persisted, cell


def test_no_widening_against_snapshot():
    old = json.loads((ROOT / "tests/security/snapshot.json").read_text())
    assert SNAPSHOT.widening(old, SNAPSHOT.build()) == []


def test_snapshot_matches_current_surface():
    old = json.loads((ROOT / "tests/security/snapshot.json").read_text())
    assert old == SNAPSHOT.build()


def test_widening_covers_new_cells_components_enums_and_bounds():
    import copy
    snap = SNAPSHOT.build()
    assert SNAPSHOT.widening(snap, copy.deepcopy(snap)) == []
    new = copy.deepcopy(snap)
    new["cells"].append(dict(new["cells"][0], predicate="target=newcell"))
    assert any("new cell" in p for p in SNAPSHOT.widening(snap, new))
    new = copy.deepcopy(snap)
    new["cells"][0]["resultFilterClass"] = "simNumbers"
    assert any("resultFilterClass" in p for p in SNAPSHOT.widening(snap, new))
    new = copy.deepcopy(snap)
    new["manifests"]["dikciz"]["components"].append({
        "tag": "activity", "name": ".New", "exported": "true",
        "permission": None, "authorities": None})
    assert any("new component" in p for p in SNAPSHOT.widening(snap, new))
    new = copy.deepcopy(snap)
    for schema in new["schemas"].values():
        for spec in schema.get("properties", {}).values():
            if isinstance(spec, dict) and "maximum" in spec:
                spec["maximum"] += 1
                break
        else:
            continue
        break
    assert any("maximum widened" in p for p in SNAPSHOT.widening(snap, new))
    new = copy.deepcopy(snap)
    new["events"]["types"]["newEvent"] = "Time"
    assert any("new event" in p for p in SNAPSHOT.widening(snap, new))
    new = copy.deepcopy(snap)
    new["explicitGrants"]["resourceControl"].append(
        "command.resourceControl.target.newthing")
    assert any("explicit grants" in p for p in SNAPSHOT.widening(snap, new))


def test_bundled_widget_ids_match_assets_and_activation_list():
    assets = sorted(p.name for p in (ROOT / "app/src/dikciz/assets/widget-library").iterdir() if p.is_dir())
    activation = (ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz/DikcizActivationPins.kt").read_text()
    for package_id in assets:
        assert f'"{package_id}"' in activation
