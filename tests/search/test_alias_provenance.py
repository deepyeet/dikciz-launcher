"""AN-PR1a: provenance/crowding gate and the two new
check-app-aliases.py rules (E6 window §1.4), each exercised
with a broken sample."""

import importlib.util
import json
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]


def load_script(name, filename):
    spec = importlib.util.spec_from_file_location(
        name, ROOT / "scripts" / filename)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def run_alias_check(tmp_path, entries):
    catalog = {
        "schemaVersion": 1,
        "shortAliasAllowlist": ["ai", "pw", "tv", "qr"],
        "controlledVocabulary": ["chat"] * 80,
        "entries": entries,
    }
    # Pad past the 500-entry band with valid filler packages.
    catalog["entries"] = entries + [
        {"packageName": f"com.filler{i}.app",
         "aliases": [{"term": "chat"}]}
        for i in range(500)
    ]
    path = tmp_path / "app-aliases.json"
    path.write_text(json.dumps(catalog))
    return subprocess.run(
        [sys.executable, str(ROOT / "scripts/check-app-aliases.py"),
         str(path)],
        capture_output=True, text=True)


def test_case_only_duplicate_names_both(tmp_path):
    result = run_alias_check(tmp_path, [
        {"packageName": "com.Slack",
         "aliases": [{"term": "chat"}]},
        {"packageName": "com.slack",
         "aliases": [{"term": "chat"}]},
    ])
    assert result.returncode == 1
    assert "com.Slack" in result.stdout
    assert "com.slack" in result.stdout
    assert "differ only in case" in result.stdout


def test_invalid_package_names_rejected(tmp_path):
    for bad in ("com.f-secure.vpn", "single", "com.9lives.app",
                "com..app", "_com.example.app"):
        result = run_alias_check(tmp_path, [
            {"packageName": bad, "aliases": [{"term": "chat"}]},
        ])
        assert result.returncode == 1, bad
        assert "bad packageName" in result.stdout, bad


def test_production_catalog_passes_both_checks():
    for script in ("check-app-aliases.py",
                   "check-alias-provenance.py"):
        result = subprocess.run(
            [sys.executable, str(ROOT / "scripts" / script)],
            capture_output=True, text=True)
        assert result.returncode == 0, (script, result.stdout)


def test_provenance_check_catches_unconfirmed_package(tmp_path):
    provenance = load_script(
        "check_alias_provenance", "check-alias-provenance.py")
    catalog = json.loads(provenance.CATALOG.read_text())
    catalog["entries"].append(
        {"packageName": "com.invented.example",
         "aliases": [{"term": "chat"}]})
    broken = tmp_path / "app-aliases.json"
    broken.write_text(json.dumps(catalog))
    errors, _, _ = provenance.check(catalog_path=broken)
    assert any("com.invented.example" in e for e in errors)
