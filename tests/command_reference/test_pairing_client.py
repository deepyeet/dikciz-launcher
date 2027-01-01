"""C3: frecency-control.py pair, shared vectors with the phone."""

from __future__ import annotations

import argparse
import importlib.util
import json
import os
import stat
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "frecency_control", ROOT / "scripts" / "frecency-control.py",
)
fc = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(fc)


def vectors() -> dict:
    return json.loads(
        (ROOT / "tests" / "fixtures" / "pairing-vectors.json").read_text(),
    )


def pair_args(token_file: Path) -> argparse.Namespace:
    return argparse.Namespace(
        token_file=token_file,
        host="127.0.0.1",
        port=19002,
        timeout_seconds=10.0,
        log_file=token_file.parent / "log",
        bearer_token_env=fc.DEFAULT_BEARER_TOKEN_ENV,
        operation="pair",
    )


def test_shared_vectors() -> None:
    document = vectors()
    for vector in document["vectors"]:
        assert fc.pair_code_for_token(vector["token"]) == vector["code"]
        assert fc.normalize_pair_code(vector["code"]) == vector["normalized"]
        assert fc.pair_code_has_valid_check(vector["code"])
        assert fc.normalize_pair_code(
            vector["code"].lower().replace("-", " "),
        ) == vector["normalized"]
    assert not fc.pair_code_has_valid_check(document["invalidCheck"])


def test_pair_refuses_overwrite_and_leaves_file(tmp_path: Path) -> None:
    token_file = tmp_path / "token"
    token_file.write_text("existing\n")
    with pytest.raises(fc.FrecencyControlError):
        fc.pair_client(pair_args(token_file))
    assert token_file.read_text() == "existing\n"


def test_pair_success_mode_and_no_token_printed(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys,
) -> None:
    token_file = tmp_path / "nested" / "token"
    seen: dict[str, str] = {}

    def fake_probe(arguments, expected_id: str) -> bool:
        seen["id"] = expected_id
        seen["authorization"] = fc.remote_authorization(arguments)
        return True

    monkeypatch.setattr(fc, "_probe_paired", fake_probe)
    assert fc.pair_client(pair_args(token_file)) == fc.EXIT_SUCCESS
    out = capsys.readouterr().out
    token = token_file.read_text().strip()
    assert token.startswith("dkt1.")
    assert token not in out
    assert token.split(".")[2] not in out
    assert fc.pair_code_for_token(token) in out
    assert f"Connected, id ends {seen['id'][-4:]}" in out
    assert seen["authorization"] == f"Bearer {token}"
    assert stat.S_IMODE(os.stat(token_file).st_mode) == 0o600


def test_pair_timeout_deletes_created_file(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys,
) -> None:
    token_file = tmp_path / "token"
    monkeypatch.setattr(fc, "_probe_paired", lambda *_: False)
    monkeypatch.setattr(fc, "PAIR_WAIT_SECONDS", 0.0)
    assert fc.pair_client(pair_args(token_file)) == fc.EXIT_CLIENT_FAILURE
    assert not token_file.exists()
    assert "Not connected. Run pair again." in capsys.readouterr().out


def test_pair_keyboard_interrupt_deletes_created_file(
    tmp_path: Path, monkeypatch: pytest.MonkeyPatch, capsys,
) -> None:
    token_file = tmp_path / "token"

    def interrupt(*_):
        raise KeyboardInterrupt

    monkeypatch.setattr(fc, "_probe_paired", interrupt)
    assert fc.pair_client(pair_args(token_file)) == fc.EXIT_CLIENT_FAILURE
    assert not token_file.exists()
    assert "Not connected. Run pair again." in capsys.readouterr().out
