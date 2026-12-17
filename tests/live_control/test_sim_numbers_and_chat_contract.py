"""Direct SIM numbers through the native command surface."""

import json
import time
import uuid

import pytest

from . import *
from .test_native_data import PROTOCOLS, grant_permissions, native_call

PHONE_STATE = "android.permission.READ_PHONE_STATE"
PHONE_NUMBERS = "android.permission.READ_PHONE_NUMBERS"
from .fixtures import websocket_control


def reopen_home():
    run_device_operation("app-start", PACKAGE_NAME=DIKCIZ_DEBUG_PACKAGE,
                               ACTIVITY=DIKCIZ_DEBUG_ACTIVITY)
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        try:
            snapshot = native_call("http", "snapshot")
            if any(node.get("semanticId") == "permission:dismiss" for node in snapshot["nodes"]):
                native_call("http", "tap", {"semanticId": "permission:dismiss"})
            return
        except AssertionError:
            print("fixture_waiting_for_home_ui_after_permission_change")
            time.sleep(0.2)
    raise AssertionError("Home UI did not recover after the permission change")


@pytest.mark.parametrize("protocol", PROTOCOLS)
def test_sim_numbers_native_permission_and_pagination(websocket_control, protocol):
    package = DIKCIZ_DEBUG_PACKAGE
    previous = device_command("dumpsys package " + package)
    granted = {permission: permission + ": granted=true" in previous for permission in (PHONE_STATE, PHONE_NUMBERS)}
    try:
        grant_permissions((PHONE_STATE,))
        device_command("pm revoke " + package + " " + PHONE_NUMBERS)
        reopen_home()
        partial = native_call(protocol, "simList")
        assert partial["phoneNumberPermissionGranted"] is False
        assert partial["permissionRequest"]["requirementId"] == "phoneNumbers"
        assert partial["permissionRequest"]["autoRequested"] is False
        assert isinstance(partial["items"], list)
        for item in partial["items"]:
            assert item["phoneNumber"] is None
            assert item["phoneNumberStatus"] == "permission_required"
        review = native_call(protocol, "simList", {"autoRequestPermissions": True})
        assert review["permissionRequest"]["requestedRequirementId"] == "phoneNumbers"
        assert review["permissionRequest"]["autoRequested"] is True
        grant_permissions((PHONE_NUMBERS,))
        complete = native_call(protocol, "simList")
        assert complete["phoneNumberPermissionGranted"] is True
        assert "permissionRequest" not in complete
        assert [item["subscriptionId"] for item in complete["items"]] == [item["subscriptionId"] for item in partial["items"]]
        for item in complete["items"]:
            assert item["phoneNumberStatus"] in {"available", "unavailable", "access_denied", "unsupported"}
            if item["phoneNumberStatus"] == "available":
                assert isinstance(item["phoneNumber"], str) and item["phoneNumber"].strip()
            else:
                assert item["phoneNumber"] is None
        device_command("appops set " + package + " READ_PHONE_NUMBERS ignore")
        denied = native_call(protocol, "simList")
        assert denied["phoneNumberPermissionGranted"] is True
        for item in denied["items"]:
            assert item["phoneNumber"] is None
            assert item["phoneNumberStatus"] in {"unavailable", "access_denied"}
        device_command("appops set " + package + " READ_PHONE_NUMBERS allow")
        identifiers = []
        for offset in range(len(complete["items"]) + 1):
            page = native_call(protocol, "simList", {"limit": 1, "offset": offset})
            identifiers.extend(item["subscriptionId"] for item in page["items"])
            assert page["hasMore"] is (offset + 1 < len(complete["items"]))
        assert identifiers == [item["subscriptionId"] for item in complete["items"]]
        assert native_call(protocol, "simList", {"offset": 10000})["items"] == []
        for invalid in ({"limit": 0}, {"limit": 201}, {"offset": -1}, {"unknown": True}):
            native_call(protocol, "simList", invalid, error="validation_failed")
        device_command("pm revoke " + package + " " + PHONE_STATE)
        reopen_home()
        native_call(protocol, "simList", error="native_permission_telephony")
    finally:
        device_command("appops set " + package + " READ_PHONE_NUMBERS default")
        for permission, was_granted in granted.items():
            operation = "grant" if was_granted else "revoke"
            device_command("pm " + operation + " " + package + " " + permission)
        reopen_home()


@pytest.mark.parametrize("binding", ["html", "lua"])
def test_sim_numbers_embedded_bindings_match_native_result(websocket_control, binding):
    from .test_entrypoint_parity import parity_html_configuration, wait_for_parity_response

    package = DIKCIZ_DEBUG_PACKAGE
    previous = device_command("dumpsys package " + package)
    granted = {permission: permission + ": granted=true" in previous for permission in (PHONE_STATE, PHONE_NUMBERS)}
    grant_permissions((PHONE_STATE, PHONE_NUMBERS))
    original = native_call("http", "configGet")["config"]
    expected = native_call("http", "simList")
    try:
        if binding == "html":
            javascript = """window.addEventListener("dikciz-ready", async () => {
  const response = await dikciz.command("simList", {});
  await selfWidget.patchState({parityResponse: response});
});"""
            configured = parity_html_configuration(original, javascript)
            native_call("http", "configReplace", {"config": configured})
            assert wait_for_parity_response(websocket_control) == expected
        else:
            source = """function on_event(event)
  local reply = context.requestJson({type = "simList"})
  return { actions = {{ type = "patchState", values = { parityReply = reply } }} }
end"""
            configured = automation_configuration(original, source, {}, ["manualTrigger"], ["patchState"],
                [{"event": "manual", "minimumIntervalMilliseconds": 0, "coalescingKey": "sim-contract"}])
            native_call("http", "configReplace", {"config": configured})
            native_call("http", "automationTrigger", {"scriptId": AUTOMATION_LIVE_SCRIPT_ID})
            deadline = time.monotonic() + 40
            observed = None
            while time.monotonic() < deadline:
                config = native_call("http", "configGet")["config"]
                script = next(item for item in config["scripts"] if item["id"] == AUTOMATION_LIVE_SCRIPT_ID)
                observed = script["state"].get("parityReply")
                if isinstance(observed, str):
                    break
                time.sleep(0.2)
            assert isinstance(observed, str), "The Lua SIM read did not save its response"
            response = json.loads(observed)
            assert response["type"] == "result"
            assert response["result"] == expected
    finally:
        native_call("http", "configReplace", {"config": original})
        for permission, was_granted in granted.items():
            operation = "grant" if was_granted else "revoke"
            device_command("pm " + operation + " " + package + " " + permission)
        reopen_home()
