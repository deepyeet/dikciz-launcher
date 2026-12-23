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


def check_broken_provenance(tmp_path, mutate):
    provenance = load_script(
        "check_alias_provenance", "check-alias-provenance.py")
    record = json.loads(provenance.PROVENANCE.read_text())
    mutate(record["packages"])
    broken = tmp_path / "alias-provenance-ids-v1.json"
    broken.write_text(json.dumps(record))
    errors, _, _ = provenance.check(provenance_path=broken)
    return errors


def test_exact_flags_fixture_catches_dropped_flag(tmp_path):
    # Dropping one flag leaves the package confirmed by its
    # other source; only the exact-flags fixture catches it.
    def drop_one(packages):
        package = next(
            p for p, sources in packages.items()
            if len(sources) >= 2)
        packages[package] = packages[package][1:]

    errors = check_broken_provenance(tmp_path, drop_one)
    assert any("exact flags fixture: source counts" in e
               for e in errors)


def test_exact_flags_fixture_catches_swapped_flag(tmp_path):
    # Swapping S1/S5 between two packages keeps every source
    # count and the merged distribution identical; only the
    # packages digest catches it.
    def swap(packages):
        with_s1 = next(
            p for p, sources in packages.items()
            if "S1-fdroid" in sources
            and "S5-uadng" not in sources)
        with_s5 = next(
            p for p, sources in packages.items()
            if "S5-uadng" in sources
            and "S1-fdroid" not in sources)
        packages[with_s1] = [
            "S5-uadng" if s == "S1-fdroid" else s
            for s in packages[with_s1]]
        packages[with_s5] = [
            "S1-fdroid" if s == "S5-uadng" else s
            for s in packages[with_s5]]

    errors = check_broken_provenance(tmp_path, swap)
    assert any("exact flags fixture: packages digest" in e
               for e in errors)
    assert not any("source counts" in e for e in errors)
