"""Public-prep review regressions (R1/G1/G5).

Each test pins a claim the branch makes in a Makefile recipe,
a script or the docs, so the claim cannot silently become
false again: backup-compare must actually rerun, the
reproducible check must compare exactly one APK, the backup
password must not be shown inline, and the signing-key claim
must stay conditional until the D0 tranche removes the
legacy pipeline signing job.
"""

import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def read(relative):
    return (ROOT / relative).read_text()


def test_backup_compare_forces_a_rerun():
    makefile = read("Makefile")
    assert ".PHONY: backup-compare" in makefile
    recipe = makefile.split("backup-compare:", 1)[1]
    recipe = recipe.split("\ncheck-images:", 1)[0]
    # The archive paths and password arrive by environment,
    # which Gradle does not track as inputs, so the recipe
    # must clean the test task or a repeat run can be
    # UP-TO-DATE and compare nothing.
    clean = recipe.index(":app:cleanTestDikcizDebugUnitTest")
    test = recipe.index(":app:testDikcizDebugUnitTest")
    assert clean < test


def test_reproducible_check_asserts_exactly_one_apk():
    script = read("scripts/check-reproducible-build.sh")
    assert "head -n 1" not in script
    assert '"$apk_count" -ne 1' in script
    assert "expected exactly one" in script
    subprocess.run(
        ["bash", "-n", "scripts/check-reproducible-build.sh"],
        cwd=ROOT, check=True,
    )


def test_backup_password_is_not_inline_in_docs():
    docs = read("docs/backups.md")
    # No FRECENCY_BACKUP_PASSWORD=<value> assignment: the
    # password is read without echo, never typed into a
    # command line that lands in shell history.
    assert not re.search(r"FRECENCY_BACKUP_PASSWORD(_B)?=\S", docs)
    assert "read -rsp" in docs
    # The optional second-archive password is documented.
    assert "FRECENCY_BACKUP_PASSWORD_B" in docs


def test_signing_key_claim_is_conditional_until_d0():
    docs = read("docs/source-development.md")
    # pipeline.yml still holds signing secrets until D0, so
    # the unqualified claim must not appear.
    assert "no workflow holds a signing key" not in docs
    assert "pipeline.yml" in docs
    assert "D0" in docs
    workflow = read(".github/workflows/frecency-test.yml")
    assert "Releases are signed off GitHub" not in workflow
    assert "no\n# job in this file may gain a signing secret" in workflow
