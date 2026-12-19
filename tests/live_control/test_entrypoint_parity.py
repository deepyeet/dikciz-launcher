"""Compare operation results through the real control bindings."""

import base64
import subprocess
import uuid

from . import *
from . import test_remote_device_control as REMOTE


PARITY_WIDGET_ID = "entrypoint-parity"
PARITY_PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
def wait_for_disabled_accessibility(connection: socket.socket) -> None:
    deadline = time.monotonic() + ACCESSIBILITY_SERVICE_READY_TIMEOUT_SECONDS
    while time.monotonic() < deadline:
        status = AUTOMATION.request(connection, AUTOMATION.TYPE_AUTOMATION_STATUS)
        if status["androidAccess"][ACCESSIBILITY_CAPABILITY] is False:
            return
        time.sleep(CONTROL_PLANE_RETRY_INTERVAL_SECONDS)
    raise AssertionError("Android Accessibility service remained enabled after revocation")


PARITY_HTML_RECOVERY_SCRIPT = """window.addEventListener("dikciz-ready", async () => {
  let response;
  try {
    response = await dikciz.command("accessibilitySnapshot", { autoRequestPermissions: false });
  } catch (error) {
    response = { code: error.code, message: error.message, permissionRequest: error.permissionRequest ?? { missingRecovery: true } };
  }
  await selfWidget.patchState({ parityResponse: response });
});"""


def parity_html_configuration(original: dict[str, Any], javascript: str) -> dict[str, Any]:
    configured = copy.deepcopy(original)
    page = configuration_page(configured, FIXTURE_HOME_PAGE_ID)
    page["widgets"] = [{
        "id": PARITY_WIDGET_ID,
        "type": "html",
        "title": "Control parity",
        "html": "<article><h2>Control parity</h2></article>",
        "css": "body{color:white;background:#101722}",
        "javascript": javascript,
        "state": {},
        "enabled": True,
        "cell": {"column": 0, "row": 0, "columnSpan": 4, "rowSpan": 6},
    }]
    configured["launcher"]["home"]["selectedPageId"] = FIXTURE_HOME_PAGE_ID
    return configured


def wait_for_parity_response(connection: socket.socket) -> dict[str, Any]:
    deadline = time.monotonic() + CONFIGURATION_SAVE_TIMEOUT_SECONDS
    observed = None
    while time.monotonic() < deadline:
        configured = AUTOMATION.require_configuration(AUTOMATION.request(connection, AUTOMATION.TYPE_CONFIG_GET))
        observed = configuration_widget(configured, PARITY_WIDGET_ID)["state"].get("parityResponse")
        if isinstance(observed, dict):
            return observed
        time.sleep(CONTROL_PLANE_RETRY_INTERVAL_SECONDS)
    raise AssertionError(f"HTML control reply did not arrive: {observed!r}")


def test_entrypoint_parity_html_preserves_permission_recovery(websocket_control: socket.socket) -> None:
    originally_enabled = AUTOMATION.request(websocket_control, AUTOMATION.TYPE_AUTOMATION_STATUS)["androidAccess"]["accessibility"]
    original = AUTOMATION.require_configuration(AUTOMATION.request(websocket_control, AUTOMATION.TYPE_CONFIG_GET))
    emulator_dikciz_accessibility_set(False)
    try:
        wait_for_disabled_accessibility(websocket_control)
        _, expected = AUTOMATION.request_error_with_id(
            websocket_control,
            AUTOMATION.TYPE_ACCESSIBILITY_SNAPSHOT,
            autoRequestPermissions=False,
        )
        AUTOMATION.request(
            websocket_control,
            AUTOMATION.TYPE_CONFIG_REPLACE,
            config=parity_html_configuration(original, PARITY_HTML_RECOVERY_SCRIPT),
        )
        response = wait_for_parity_response(websocket_control)
        assert response == {key: expected[key] for key in ("code", "message", "permissionRequest")}
    finally:
        emulator_dikciz_accessibility_set(originally_enabled)


@pytest.mark.parametrize("protocol", ("websocket", "http", "mcp"))
def test_entrypoint_parity_png_cli_round_trip_and_overwrite(
    websocket_control: socket.socket,
    protocol: str,
) -> None:
    path = ARTIFACT_DIRECTORY / ("parity-screen-" + uuid.uuid4().hex + ".png")
    port = AUTOMATION_PORT if protocol == "websocket" else MCP_PORT
    operation = "dikciz_screenshot" if protocol == "mcp" else "screenshot"
    command = [
        "python3", str(LAB_ROOT / "scripts/frecency-control.py"), protocol, operation,
        "--host", AUTOMATION_HOST, "--port", str(port), "--png-file", str(path),
        "--log-file", "/tmp/dikciz-parity-png-client.log",
    ]
    first = subprocess.run(command, capture_output=True, text=True, timeout=REMOTE.RECOVERY_SECONDS)
    assert first.returncode == 0, (first.stdout, first.stderr)
    response = json.loads(first.stdout)
    result = response["structuredContent" if protocol == "mcp" else "result"]
    encoded = result["pngBase64"]
    image = base64.b64decode(encoded, validate=True)
    assert image.startswith(PARITY_PNG_SIGNATURE)
    assert path.read_bytes() == image
    if protocol == "mcp":
        assert next(item["data"] for item in response["content"] if item["type"] == "image") == encoded
    denied = subprocess.run(command, capture_output=True, text=True, timeout=REMOTE.RECOVERY_SECONDS)
    assert denied.returncode != 0
    assert path.read_bytes() == image
    overwritten = subprocess.run(command + ["--overwrite"], capture_output=True, text=True, timeout=REMOTE.RECOVERY_SECONDS)
    assert overwritten.returncode == 0, (overwritten.stdout, overwritten.stderr)
    result = json.loads(overwritten.stdout)["structuredContent" if protocol == "mcp" else "result"]
    assert path.read_bytes() == base64.b64decode(result["pngBase64"], validate=True)
