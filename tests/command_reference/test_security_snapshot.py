"""T1a security contracts: registry completeness, denial matrix, snapshots."""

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
WIDGET_DATA_PROJECTIONS = {
    "appCatalogue", "appIcon", "deviceInfo", "deviceState", "launcherCatalogue",
    "nfcStatus", "packageInfo", "providerCatalogue", "speechLanguages",
    "speechModelStatus", "speechRecognitionStatus", "speechVoices",
    "systemSetting", "torchControl", "vibrationControl",
}
BY_TYPE = {}
for cell in CELLS:
    BY_TYPE.setdefault(cell["type"], []).append(cell)


def test_registry_covers_every_documented_command_type():
    docs = (ROOT / "docs/command-reference.md").read_text()
    documented = set(re.findall(r"Ordinary command: `(\w+)`", docs))
    assert len(documented) == 226
    assert documented <= set(BY_TYPE)
    assert set(BY_TYPE) - documented == {"customAppMotion", "customAppLog"}


def test_partition_disjoint():
    ids = [(c["type"], c["predicate"]) for c in CELLS]
    assert len(ids) == len(set(ids))


def test_denial_matrix_widget_and_custom():
    sensitive = {"SHELL", "INSTALL", "TOKENS", "CONFIG", "LAUNCHER", "BACKUP",
                 "AUDIT", "CLIPBOARD", "COMMS", "AUTOMATION"}
    for cell in CELLS:
        if cell["bucket"] in sensitive or (
            cell["bucket"].startswith("DATA_") and cell["type"] not in WIDGET_DATA_PROJECTIONS
        ):
            # Documented widget projections only; every other data cell denies.
            assert not cell["widgetAllowed"], cell
        if cell["bucket"] in sensitive:
            assert not cell["customAppAllowed"], cell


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
    new = SNAPSHOT.build()
    assert old["cells"] == new["cells"]
    assert old["baseTools"] == new["baseTools"]
    assert old["manifests"] == new["manifests"]


def test_bundled_widget_ids_match_assets_and_activation_list():
    assets = sorted(p.name for p in (ROOT / "app/src/dikciz/assets/widget-library").iterdir() if p.is_dir())
    activation = (ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz/DikcizActivationPins.kt").read_text()
    for package_id in assets:
        assert f'"{package_id}"' in activation
