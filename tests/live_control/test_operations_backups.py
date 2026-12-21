"""Encrypted portable snapshots, validation and restore on the isolated emulator."""

import base64
import copy
import json
import os
import subprocess
import uuid

import pytest

from . import *
from .test_native_data import native_call, PROTOCOLS

PASSPHRASE = "EXAMPLE-DO-NOT-USE"


def read_archive(path):
    content = bytearray()
    offset = 0
    while True:
        row = native_call("http", "fileRead", {"path": path, "offset": offset, "limit": 65536})
        part = base64.b64decode(row["dataBase64"])
        content.extend(part)
        if row["eof"]:
            return bytes(content)
        offset += len(part)


def upload_archive(content):
    path = "/sdcard/Android/data/" + DIKCIZ_DEBUG_PACKAGE + "/files/" + uuid.uuid4().hex + ".dikciz-backup"
    for offset in range(0, len(content), 65536):
        native_call("http", "fileWrite", {"path": path, "offset": offset,
                    "dataBase64": base64.b64encode(content[offset:offset + 65536]).decode(),
                    "overwrite": offset == 0})
    return path


def transform_archive(tmp_path, mode, content):
    source, destination = tmp_path / "input.bin", tmp_path / "output.bin"
    source.write_bytes(content)
    subprocess.run(["java", str(LAB_ROOT / "tests/fixtures/BackupArchiveFixture.java"),
                    mode, str(source), str(destination)], check=True, capture_output=True, timeout=30,
                   env={**os.environ, "DIKCIZ_BACKUP_FIXTURE_PASSPHRASE": PASSPHRASE})
    return destination.read_bytes()


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_operations_backup_round_trip(websocket_control, protocol, tmp_path):
    ports = native_call("http", "fileRead", {"path": "/sdcard/Frecency/control/ports.json"}, allowed_errors=("file_not_found",))
    # P0-1 fixture: custom content in the backup must survive a
    # restore onto a tree that has since diverged (the staged
    # rename wipe restored the starter instead).
    fixture = AUTOMATION.request(websocket_control, "configGet")["config"]
    fixture["launcher"]["home"]["pages"][0]["title"] = "Backup fixture home"
    AUTOMATION.request(websocket_control, "configReplace", config=fixture)
    backup = native_call(protocol, "backupCreate", {"passphrase": PASSPHRASE})
    diverged = copy.deepcopy(fixture)
    diverged["launcher"]["home"]["pages"][0]["title"] = "Diverged home"
    AUTOMATION.request(websocket_control, "configReplace", config=diverged)
    encoded = read_archive(backup["path"])
    assert encoded.startswith(b"DIKCIZB1")
    decoded = json.loads(transform_archive(tmp_path, "decrypt", encoded))
    # New archives carry no chat section and no provider-key flag.
    assert "chat" not in decoded and "includesApiKeys" not in decoded
    assert all(not row["path"].startswith("control/") for row in decoded["files"])
    preview = native_call(protocol, "backupPreview", {"path": backup["path"], "passphrase": PASSPHRASE})
    assert preview["state"] == "ready_for_confirmation" and preview["legacyChatIgnored"] is False
    assert "conversations" not in preview and "profiles" not in preview
    native_call(protocol, "backupRestore", {"previewId": preview["previewId"], "sha256": preview["sha256"], "confirm": False},
                error="validation_failed")
    restored = native_call(protocol, "backupRestore", {"previewId": preview["previewId"], "sha256": preview["sha256"], "confirm": True})
    assert restored["state"] == "restored" and not restored["automationActivated"]
    observed_ports = native_call("http", "fileRead", {"path": "/sdcard/Frecency/control/ports.json"}, allowed_errors=("file_not_found",))
    if "dataBase64" in ports:
        assert observed_ports["dataBase64"] == ports["dataBase64"]
    else:
        assert observed_ports["code"] == ports["code"] == "file_not_found"
    document = AUTOMATION.request(websocket_control, "configGet")["config"]
    assert "scripts" not in document and "automation" not in document
    assert document["launcher"]["home"]["pages"][0]["title"] == "Backup fixture home"


def test_operations_backup_legacy_chat_section_ignored(websocket_control, tmp_path):
    # An archive written before the built-in chat was removed: its chat
    # section is accepted and ignored, never staged or restored.
    backup = native_call("http", "backupCreate", {"passphrase": PASSPHRASE})
    decoded = json.loads(transform_archive(tmp_path, "decrypt", read_archive(backup["path"])))
    decoded["chat"] = {"conversations": [{"id": "legacy"}], "profiles": [], "messages": []}
    decoded["includesApiKeys"] = True
    archive = transform_archive(tmp_path, "encrypt", json.dumps(decoded).encode())
    preview = native_call("http", "backupPreview", {"path": upload_archive(archive), "passphrase": PASSPHRASE})
    assert preview["state"] == "ready_for_confirmation" and preview["legacyChatIgnored"] is True
    restored = native_call("http", "backupRestore", {"previewId": preview["previewId"],
                           "sha256": preview["sha256"], "confirm": True})
    assert restored["state"] == "restored"


def test_operations_backup_validation_and_secret_boundaries(websocket_control, tmp_path):
    backup = native_call("http", "backupCreate", {"passphrase": PASSPHRASE})
    encoded = read_archive(backup["path"])
    decoded = json.loads(transform_archive(tmp_path, "decrypt", encoded))
    native_call("http", "backupPreview", {"path": backup["path"], "passphrase": "ANOTHER-EXAMPLE-DO-NOT-USE"},
                error="backup_decryption_failed")
    damaged = bytearray(encoded)
    damaged[-1] ^= 1
    native_call("http", "backupPreview", {"path": upload_archive(damaged), "passphrase": PASSPHRASE},
                error="backup_decryption_failed")
    original = AUTOMATION.request(websocket_control, "configGet")["config"]
    for path in ("../outside", "/absolute", "pages/../outside", "control/remote-auth.json"):
        hostile = copy.deepcopy(decoded)
        hostile["files"][0]["path"] = path
        archive = transform_archive(tmp_path, "encrypt", json.dumps(hostile).encode())
        native_call("http", "backupPreview", {"path": upload_archive(archive), "passphrase": PASSPHRASE},
                    error="validation_failed")
    assert AUTOMATION.request(websocket_control, "configGet")["config"] == original
    preview = native_call("http", "backupPreview", {"path": backup["path"], "passphrase": PASSPHRASE})
    native_call("http", "backupRestore", {"previewId": preview["previewId"], "sha256": "0" * 64, "confirm": True},
                error="validation_failed")


def backup_checkpoint(identifier):
    import shlex
    path = "files/backup-work/restore.json"
    statement = "mkdir -p files/backup-work && printf %s " + shlex.quote(json.dumps({"id": identifier})) + " > " + path
    device_command("run-as " + DIKCIZ_DEBUG_PACKAGE + " sh -c " + shlex.quote(statement))


def backup_committed_marker(identifier):
    import shlex
    path = "files/backup-work/restore-committed.json"
    statement = "mkdir -p files/backup-work && printf %s " + shlex.quote(json.dumps({"id": identifier})) + " > " + path
    device_command("run-as " + DIKCIZ_DEBUG_PACKAGE + " sh -c " + shlex.quote(statement))


def backup_rollback_copy(identifier):
    import shlex
    target = "files/backup-work/rollback/" + identifier
    roots = "pages widget-library themes fonts wallpapers config.json .bundled-starter"
    device_command("run-as " + DIKCIZ_DEBUG_PACKAGE + " mkdir -p " + target)
    statement = "set -o pipefail; tar -cf - -C /sdcard/Frecency " + roots + " | run-as " + DIKCIZ_DEBUG_PACKAGE + " tar -xf - -C " + target
    device_command(statement)


@pytest.mark.parametrize("committed", [False, True])
def test_operations_backup_restart_checkpoint(websocket_control, committed):
    from .test_native_data import wait_native_control
    identifier = str(uuid.uuid4())
    if committed:
        archive = native_call("http", "backupCreate", {"passphrase": PASSPHRASE})
        preview = native_call("http", "backupPreview", {"path": archive["path"], "passphrase": PASSPHRASE})
        identifier = preview["previewId"]
        native_call("http", "backupRestore", {"previewId": identifier, "sha256": preview["sha256"], "confirm": True})
    original = AUTOMATION.request(websocket_control, "configGet")["config"]
    backup_rollback_copy(identifier)
    copied = device_command("run-as " + DIKCIZ_DEBUG_PACKAGE + " cat files/backup-work/rollback/" + identifier + "/config.json")
    copied_document = json.loads(copied)
    assert copied_document["logging"]["level"] == original["logging"]["level"], copied
    (ARTIFACT_DIRECTORY / ("rollback-copy-" + str(committed) + ".json")).write_text(copied)
    changed = copy.deepcopy(original)
    changed["launcher"]["home"]["pages"][0]["title"] = "Checkpoint changed home"
    AUTOMATION.request(websocket_control, "configReplace", config=changed)
    device_command("am force-stop " + DIKCIZ_DEBUG_PACKAGE)
    backup_checkpoint(identifier)
    if committed:
        # The private committed marker is the commit record now; a matching
        # marker means recovery must not roll back.
        backup_committed_marker(identifier)
    restore_system_home()
    wait_native_control("http")
    restored = native_call("http", "configGet")["config"]
    (ARTIFACT_DIRECTORY / ("rollback-expected-" + str(committed) + ".json")).write_text(json.dumps(changed if committed else original))
    (ARTIFACT_DIRECTORY / ("rollback-actual-" + str(committed) + ".json")).write_text(json.dumps(restored))
    assert restored == (changed if committed else original)
    assert "restore.json" not in device_command("run-as " + DIKCIZ_DEBUG_PACKAGE + " ls files/backup-work")


def test_operations_backup_damaged_checkpoint_is_recoverable(websocket_control):
    from .test_native_data import wait_native_control
    device_command("am force-stop " + DIKCIZ_DEBUG_PACKAGE)
    backup_checkpoint("invalid")
    try:
        restore_system_home()
        wait_native_control("http")
        assert device_command("pidof " + DIKCIZ_DEBUG_PACKAGE).strip()
        assert native_call("http", "deviceInfo")["application"]["packageName"] == DIKCIZ_DEBUG_PACKAGE
    finally:
        device_command("run-as " + DIKCIZ_DEBUG_PACKAGE + " rm files/backup-work/restore.json")
        device_command("am force-stop " + DIKCIZ_DEBUG_PACKAGE)
        restore_system_home()
        wait_native_control("http")
