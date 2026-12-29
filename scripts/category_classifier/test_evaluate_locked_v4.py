#!/usr/bin/env python3
"""CL-4 evaluate: commitment verify + one-shot refusal."""
import hashlib
import json
import pathlib
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
SCRIPT = pathlib.Path(__file__).parent / "evaluate_locked_test_v4.py"
MODEL = (ROOT / "app/src/dikciz/assets/categories"
         / "classifier-model-v1.json")


def main():
    rows = [{
        "packageName": "org.example.notes", "name": "Notes",
        "nameEn": "Notes", "domain": "notes_tasks",
        "bucket": "Productivity", "acceptableDomains": [],
        "labelTier": "consensus", "permissions": [],
        "descriptionTokens": ["notes"],
        "developerGroup": "org.example",
    }]
    canonical = json.dumps(rows, sort_keys=True,
                           separators=(",", ":"),
                           ensure_ascii=False).encode()
    with tempfile.TemporaryDirectory() as tmp:
        tmp = pathlib.Path(tmp)
        sealed = tmp / "sealed.json"
        text = json.dumps(
            {"version": 4, "rows": rows,
             "rowsSha256": hashlib.sha256(canonical).hexdigest()},
            indent=1, sort_keys=True) + "\n"
        sealed.write_text(text)
        commitment = tmp / "commitment.json"
        commitment.write_text(json.dumps({
            "nRows": 1,
            "sealedRowsSha256":
                hashlib.sha256(canonical).hexdigest(),
            "sealedFileSha256":
                hashlib.sha256(text.encode()).hexdigest(),
        }))
        out = tmp / "eval.json"
        command = [sys.executable, str(SCRIPT),
                   "--locked-path", str(sealed),
                   "--commitment", str(commitment),
                   "--base-model", str(MODEL),
                   "--candidate-model", str(MODEL),
                   "--out", str(out)]
        result = subprocess.run(command, capture_output=True,
                                text=True)
        assert result.returncode == 0, result.stderr
        record = json.loads(out.read_text())
        assert record["lockedRows"] == 1
        assert record["shipNewModel"] is False
        # One-shot: second run refuses.
        result = subprocess.run(command, capture_output=True,
                                text=True)
        assert result.returncode == 1
        assert "already recorded" in result.stderr
        # Tampered sealed file fails commitment check.
        sealed.write_text(text.replace("Notes", "Chat"))
        out.unlink()
        result = subprocess.run(command, capture_output=True,
                                text=True)
        assert result.returncode == 1
        assert "does not match" in result.stderr
    print("evaluate-locked-v4 test OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
