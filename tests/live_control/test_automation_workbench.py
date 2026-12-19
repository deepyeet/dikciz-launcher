"""Causal automation history and the Diagnostics debugger screen.

The assistant instruction library (skills/agents/rules) and its
assistantLibrary* tools were removed in 0.96.0; the debugger now
lives under Settings > Diagnostics.
"""

import concurrent.futures
import time
import uuid

from . import *
from .test_native_data import native_call
from .test_operations_ux import tap, capture, settings


def open_debugger(connection):
    settings(connection)
    tap(connection, "settings:diagnostics")
    tap(connection, "diagnostics:section:debugger")
    workbench_wait_history_row(connection)



def wait_history(**fields):
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        result = native_call("http", "automationHistory", fields)
        if result["items"]:
            return result
        time.sleep(.1)
    raise AssertionError("History was not recorded")

def test_automation_workbench_history_pages_and_validation(websocket_control):
    name = "fixture.pages." + uuid.uuid4().hex[:10]
    for index in range(13):
        native_call("http", "automationDispatch", {"sourceWidgetAddress": "1H1V-welcome", "actions": [{"type": "emitEvent", "event": name, "payload": {"index": index}}]})
    deadline = time.monotonic() + 20
    while wait_history(kind="event", name=name)["total"] != 13:
        assert time.monotonic() < deadline
    ids = []
    for offset, count, more in ((0, 5, True), (5, 5, True), (10, 3, False), (13, 0, False), (9999, 0, False)):
        page = native_call("http", "automationHistory", {"kind": "event", "name": name, "limit": 5, "offset": offset})
        assert page["total"] == 13 and len(page["items"]) == count and page["hasMore"] is more
        ids.extend(row["id"] for row in page["items"])
    assert len(set(ids)) == 13
    assert native_call("http", "automationHistory", {"name": "' OR 1=1 --"})["items"] == []
    for fields in ({"limit": 0}, {"limit": 201}, {"offset": -1}, {"offset": None}):
        native_call("http", "automationHistory", fields, error="validation_failed")
    valid = {"source": "function onEvent(event){return {actions:[]};}", "event": {"type": "fixture.sample", "payload": {}}}
    for update in ({"appId": "missing"}, {"event": None}, {"event": {"type": 4}}, {"replies": [{"type": "deviceInfo"}]}, {"language": "python"}):
        native_call("http", "automationSimulate", {**valid, **update}, error="validation_failed")
    result = native_call("http", "automationSimulate", {**valid, "source": "function onEvent(event){ throw new Error('fixture'); }"})
    assert result["outcome"] == "failed" and result["commands"] == []

def test_automation_workbench_rendered_debugger(websocket_control):
    open_debugger(websocket_control)
    capture("automation-debugger")
    tap(websocket_control, workbench_wait_history_row(websocket_control)["semanticId"])
    wait_for_snapshot_node(websocket_control, "operations:dialog:cancel")
    capture("automation-trace")
    device_command("input keyevent 4")
    device_command("input keyevent 4")



def test_automation_workbench_expired_payload_keeps_metadata(websocket_control):
    original = native_call("http", "eventJournalStatus")
    name = "fixture.expiry." + uuid.uuid4().hex[:10]
    try:
        native_call("http", "eventJournalConfigure", {"maximumEvents": 1})
        def publish(value):
            native_call("http", "automationDispatch", {"sourceWidgetAddress": "1H1V-welcome", "actions": [{"type": "emitEvent", "event": name + value, "payload": {}}]})
            return wait_history(kind="event", name=name + value)["items"][0]
        first = publish(".first")
        publish(".second")
        assert native_call("http", "automationHistory", {"recordId": first["id"]})["total"] == 1
        native_call("http", "automationHistoryEvent", {"recordId": first["id"]}, error="event_payload_expired")
    finally:
        native_call("http", "eventJournalConfigure", {key: original[key] for key in ("maximumEvents", "bufferBytes", "retentionMinutes")})

def test_automation_workbench_real_process_recovery(websocket_control):
    from .test_native_data import wait_native_control
    name = "fixture.restart." + uuid.uuid4().hex[:10]
    native_call("http", "automationDispatch", {"sourceWidgetAddress": "1H1V-welcome", "actions": [{"type": "emitEvent", "event": name, "payload": {"retained": True}}]})
    event = wait_history(kind="event", name=name)["items"][0]
    pool = concurrent.futures.ThreadPoolExecutor(max_workers=1)
    future = pool.submit(native_call, "http", "shell", {"command": "sleep 10", "root": False, "timeoutMilliseconds": 30000})
    try:
        running = wait_history(kind="command", name="shell", outcome="running")["items"][0]
        run_device_operation("app-stop", PACKAGE_NAME=DIKCIZ_DEBUG_PACKAGE)
    finally:
        run_device_operation("home-start", PACKAGE_NAME=DIKCIZ_DEBUG_PACKAGE)
        restored = wait_for_restarted_websocket_control()
        restored.close()
        wait_native_control("http")
        future.exception(timeout=45)
        pool.shutdown()
    retained = native_call("http", "automationHistory", {"recordId": running["id"]})["items"][0]
    assert retained["outcome"] == "interrupted" and retained["code"] == "process_restarted"
    assert native_call("http", "automationHistoryEvent", {"recordId": event["id"]})["payload"] == {"retained": True}

def workbench_wait_history_row(connection):
    deadline = time.monotonic() + 20
    while True:
        snapshot = AUTOMATION.request(connection, "snapshot")
        rows = [node for node in snapshot["nodes"] if node.get("semanticId", "").startswith("operations:history:row:")]
        if rows:
            return rows[0]
        assert time.monotonic() < deadline
        time.sleep(.2)

def workbench_open_history_kind(connection, index):
    open_debugger(connection)
    wait_for_snapshot_node(connection, "operations:filter")
    tap(connection, "operations:filter")
    tap(connection, "operations:filter:" + str(index))
    workbench_wait_history_row(connection)



def test_automation_workbench_dialog_trace_error_without_trigger(websocket_control):
    native_call("http", "customAppRead", {"appId": "workbench-missing-app"}, error="custom_app_not_found")
    workbench_open_history_kind(websocket_control, 4)
    deadline = time.monotonic() + 20
    while True:
        snapshot = AUTOMATION.request(websocket_control, "snapshot")
        rows = [node for node in snapshot["nodes"] if node.get("semanticId", "").startswith("operations:history:row:") and "customAppRead" in (node.get("text") or "") and "rejected" in (node.get("text") or "")]
        if rows:
            break
        assert time.monotonic() < deadline
        time.sleep(.2)
    tap(websocket_control, rows[0]["semanticId"])
    snapshot = wait_for_snapshot_node(websocket_control, "operations:dialog:message")
    assert "custom_app_not_found" in AUTOMATION.require_node(snapshot, "operations:dialog:message")["text"]
    tap(websocket_control, "operations:dialog:cancel")
    device_command("input keyevent 4")

def test_automation_workbench_omitted_payload(websocket_control):
    from .test_event_replay import emit_replay, await_replay
    status = native_call("http", "eventJournalStatus")
    name = "fixture.omitted." + uuid.uuid4().hex[:10]
    emit_replay(websocket_control, name, 0, ["\u2603" * 8000] * 3)
    assert await_replay(status, name, 1)["omittedEvents"] == 1
    record = wait_history(kind="event", name=name)["items"][0]
    native_call("http", "automationHistoryEvent", {"recordId": record["id"]}, error="event_payload_omitted")
    assert native_call("http", "automationHistory", {"recordId": record["id"]})["total"] == 1
