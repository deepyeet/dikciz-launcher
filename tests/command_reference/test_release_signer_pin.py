"""Release signer pin hygiene (D30-0).

Signing inputs are checked by presence of their names only;
no secret values are read or asserted here.
"""

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SIGNING_NAMES = {
    "SIGNING_KEY_ALIAS",
    "SIGNING_KEY_PASSWORD",
    "SIGNING_STORE_FILE",
    "SIGNING_STORE_PASSWORD",
    "DIKCIZ_RELEASE_CERT_SHA256",
}


def test_makefile_defines_well_formed_cert_pin():
    makefile = (ROOT / "Makefile").read_text()
    match = re.search(
        r"^DIKCIZ_RELEASE_CERT_SHA256\s*:?=\s*([0-9A-Fa-f:]+)\s*$",
        makefile,
        re.MULTILINE,
    )
    assert match, "Makefile must define DIKCIZ_RELEASE_CERT_SHA256"
    pin = match.group(1)
    assert re.fullmatch(r"(?:[0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}", pin), pin
    retired = "5F:" + "A2:02:5D"
    assert retired not in makefile
    assert retired not in (ROOT / "scripts/frecency-release-apk.sh").read_text()


def test_release_script_requires_signing_inputs_by_name_and_verifies_signer():
    script = (ROOT / "scripts/frecency-release-apk.sh").read_text()
    declared = re.search(r"SIGNING_VARIABLES=\(([^)]*)\)", script)
    assert declared, "release script must declare SIGNING_VARIABLES"
    assert set(declared.group(1).split()) == SIGNING_NAMES
    # Every declared input must be non-empty before building.
    assert '"${!variable:-}"' in script
    # Signer is verified against the pin with apksigner, failing
    # closed on an empty or mismatched digest.
    assert "apksigner" in script and "--print-certs" in script
    assert '[[ -n "$signer_sha256" && "$signer_sha256" == "$expected_sha256" ]]' in script


def test_makefile_passes_signing_inputs_by_name_only():
    makefile = (ROOT / "Makefile").read_text()
    for name in SIGNING_NAMES - {"SIGNING_STORE_FILE"}:
        assert f"-e {name}" in makefile or f"-e {name}=" in makefile, name
    assert "SIGNING_STORE_FILE=/work/" in makefile
