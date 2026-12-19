"""Live custom-event delivery between HTML widgets, dispatch, and the starter home."""

from . import *


CUSTOM_EVENT_FROM_HTML = "fixture.html.ready"
CUSTOM_EVENT_FROM_REMOTE = "fixture.remote.ping"
CUSTOM_EVENT_WIDGET_ID = "custom-event-bridge"
CUSTOM_EVENT_WIDGET_ADDRESS = f"1H1V-{CUSTOM_EVENT_WIDGET_ID}"
CUSTOM_EVENT_HTML_MESSAGE = "HTML emitted this event"
CUSTOM_EVENT_REMOTE_MESSAGE = "Remote emitted this event"
CUSTOM_EVENT_NOTIFICATION_TAG = "dikciz-custom-event-test"
CUSTOM_EVENT_NOTIFICATION_TITLE = "Dikciz event-driven notification"
CUSTOM_EVENT_NOTIFICATION_TEXT = "Delivered through the notification listener"

CUSTOM_EVENT_HTML = "<article class=\"fixture-card\"><h2>Custom events</h2><p id=\"event-status\">Waiting for ping.</p></article>"
CUSTOM_EVENT_CSS = ".fixture-card{box-sizing:border-box;min-height:100%;padding:16px;border:1px solid #53667e;border-radius:18px;background:#172232;color:#edf3fb;font:15px/1.45 system-ui,sans-serif}.fixture-card h2,.fixture-card p{margin:0}.fixture-card p{margin-top:10px;color:#c7d3e2}"
CUSTOM_EVENT_JAVASCRIPT = """(() => {
  const status = document.getElementById('event-status');
  const emittedKey = 'dikciz-custom-event-bridge-emitted';
  window.addEventListener('dikciz-ready', async () => {
    window.dikciz.onEvent(event => {
      if (event.type !== 'fixture.remote.ping') return;
      status.textContent = event.payload.message;
      selfWidget.patchState({remoteMessage: event.payload.message});
    });
    if (sessionStorage.getItem(emittedKey)) return;
    sessionStorage.setItem(emittedKey, 'true');
    await window.dikciz.emitEvent('fixture.html.ready', {message: 'HTML emitted this event'});
  });
})();"""


def custom_event_configuration(original: dict[str, Any]) -> dict[str, Any]:
    configured = copy.deepcopy(original)
    configuration_page(configured, FIXTURE_HOME_PAGE_ID)["widgets"].append(
        {
            "id": CUSTOM_EVENT_WIDGET_ID,
            "type": "html",
            "title": "Custom event bridge",
            "html": CUSTOM_EVENT_HTML,
            "css": CUSTOM_EVENT_CSS,
            "javascript": CUSTOM_EVENT_JAVASCRIPT,
            "state": {},
            "eventSubscriptions": [
                {
                    "event": CUSTOM_EVENT_FROM_REMOTE,
                    "minimumIntervalMilliseconds": 0,
                },
            ],
            "enabled": True,
            "cell": {"column": 0, "row": 2, "columnSpan": 4, "rowSpan": 1},
        },
    )
    return configured


def wait_for_widget_state_value(
    connection: socket.socket,
    widget_id: str,
    state_key: str,
    expected_value: Any,
) -> dict[str, Any]:
    deadline = time.monotonic() + CONFIGURATION_SAVE_TIMEOUT_SECONDS
    observed_value: Any = None
    while time.monotonic() < deadline:
        configuration = AUTOMATION.require_configuration(
            AUTOMATION.request(connection, AUTOMATION.TYPE_CONFIG_GET),
        )
        widget = configuration_widget(configuration, widget_id)
        state = widget.get("state")
        if isinstance(state, dict):
            observed_value = state.get(state_key)
        if observed_value == expected_value:
            return configuration
        time.sleep(CONTROL_PLANE_RETRY_INTERVAL_SECONDS)
    raise AssertionError(
        f"widget state did not update: {widget_id}.{state_key} observed={observed_value!r}",
    )


def test_html_custom_events_flow_through_the_live_bus_and_starter_stays_quiet(
    websocket_control: socket.socket,
) -> None:
    original = AUTOMATION.require_configuration(
        AUTOMATION.request(websocket_control, AUTOMATION.TYPE_CONFIG_GET),
    )
    configured = custom_event_configuration(original)
    try:
        AUTOMATION.request(
            websocket_control,
            AUTOMATION.TYPE_CONFIG_REPLACE,
            config=configured,
        )
        AUTOMATION.request(
            websocket_control,
            AUTOMATION.TYPE_AUTOMATION_DISPATCH,
            sourceWidgetAddress=CUSTOM_EVENT_WIDGET_ADDRESS,
            actions=[{
                "type": "emitEvent",
                "event": CUSTOM_EVENT_FROM_REMOTE,
                "payload": {"message": CUSTOM_EVENT_REMOTE_MESSAGE},
            }],
        )
        received = wait_for_widget_state_value(
            websocket_control,
            CUSTOM_EVENT_WIDGET_ID,
            "remoteMessage",
            CUSTOM_EVENT_REMOTE_MESSAGE,
        )
        widget = configuration_widget(received, CUSTOM_EVENT_WIDGET_ID)
        assert widget["eventSubscriptions"] == [
            {"event": CUSTOM_EVENT_FROM_REMOTE, "minimumIntervalMilliseconds": 0},
        ]

        _, rejected = AUTOMATION.request_error_with_id(
            websocket_control,
            AUTOMATION.TYPE_AUTOMATION_DISPATCH,
            sourceWidgetAddress=CUSTOM_EVENT_WIDGET_ADDRESS,
            actions=[{"type": "emitEvent", "event": "", "payload": {}}],
        )
        assert rejected["code"] == "validation_failed"
    finally:
        AUTOMATION.request(
            websocket_control,
            AUTOMATION.TYPE_CONFIG_REPLACE,
            config=original,
        )
    assert_starter_has_no_automatic_notification_deck(websocket_control)


def assert_starter_has_no_automatic_notification_deck(
    websocket_control: socket.socket,
) -> None:
    original = AUTOMATION.require_configuration(
        AUTOMATION.request(websocket_control, AUTOMATION.TYPE_CONFIG_GET),
    )
    try:
        starter = AUTOMATION.require_configuration(
            AUTOMATION.request(websocket_control, AUTOMATION.TYPE_RESET),
        )
        assert "scripts" not in starter and "automation" not in starter
        for page in starter["launcher"]["home"]["pages"]:
            for widget in page["widgets"]:
                subscriptions = widget.get("eventSubscriptions", [])
                assert not any(subscription["event"].startswith("notification") for subscription in subscriptions)
    finally:
        AUTOMATION.request(
            websocket_control,
            AUTOMATION.TYPE_CONFIG_REPLACE,
            config=original,
        )
