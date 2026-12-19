"""Shared observations for real scheduler lifecycle tests."""

import re

from . import AUTOMATION_ACTION_ALARM_EVENT, DIKCIZ_DEBUG_PACKAGE, device_command


def pending_alarm_records():
    dump = device_command("dumpsys alarm")
    blocks = re.split(r"(?m)^    [A-Z_]+ #\d+: ", dump)[1:]
    return [
        block.splitlines()[:8] for block in blocks
        if DIKCIZ_DEBUG_PACKAGE in block.splitlines()[0]
        and AUTOMATION_ACTION_ALARM_EVENT in block
    ]
