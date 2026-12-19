"""Fixture notification-action helpers for live tests."""

from . import *


NOTIFICATION_ACTION_ACTION_COUNT_KEY = "actionCount"
NOTIFICATION_ACTION_ACTIVITY = ".FixtureNotificationActionActivity"
NOTIFICATION_ACTION_PREFERENCES_FILE = "dikciz_notification_action.xml"
NOTIFICATION_ACTION_PREFERENCES_PATH = f"shared_prefs/{NOTIFICATION_ACTION_PREFERENCES_FILE}"
NOTIFICATION_ACTION_TIMEOUT_SECONDS = 15


def start_fixture_notification_action(package_name: str) -> None:
    device_command(f"am force-stop {package_name}")
    device_command(f"am start -W -n {package_name}/{NOTIFICATION_ACTION_ACTIVITY}")


def fixture_notification_action_count(package_name: str) -> int:
    output = device_command(f"run-as {package_name} cat {NOTIFICATION_ACTION_PREFERENCES_PATH}")
    match = re.search(
        rf'name="{NOTIFICATION_ACTION_ACTION_COUNT_KEY}" value="(?P<count>\d+)"',
        output,
    )
    assert match is not None
    return int(match.group("count"))


def wait_for_fixture_notification_action_count(
    package_name: str,
    expected_count: int,
) -> int:
    deadline = time.monotonic() + NOTIFICATION_ACTION_TIMEOUT_SECONDS
    observed_count = -1
    while time.monotonic() < deadline:
        observed_count = fixture_notification_action_count(package_name)
        if observed_count == expected_count:
            return observed_count
        time.sleep(CONTROL_PLANE_RETRY_INTERVAL_SECONDS)
    raise AssertionError(
        f"fixture notification action count did not become {expected_count}: {observed_count}",
    )
