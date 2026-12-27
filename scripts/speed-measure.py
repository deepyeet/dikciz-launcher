#!/usr/bin/env python3
"""Measure the speed table of PL-10 10.3 over adb.

Every number is read from outside the app: atrace (input events, frames),
`dumpsys gfxinfo` (late frames), `am start -W` (cold start) and
`dumpsys meminfo`. Nothing is added to the launcher.

Two builds are measured in turn, run by run, so that load on the host
moves both alike. Each must be installed, past its first-start screens,
with the app list button on Home and two pages beside each other. The
512 apps come from scripts/generate-speed-fixture.py. Touch points assume
a 1080x1920 display at 420 dpi (`wm size`, `wm density`).

The run changes the device: it switches the on-screen keyboards off and
hands the Home role to the builds, and puts both back at the end. It
refuses anything but an emulator unless --allow-device-changes is given.

Frame times of an emulator only show whether something got worse
(plan PL-0.5); the goals of the table belong to the phone.

Usage:
  scripts/speed-measure.py --build head=PKG --build base=PKG \
      --out DIR [--runs 5] [--only latency,frames,cold,memory]
"""

import argparse
import json
import math
from pathlib import Path
import re
import statistics
import subprocess
import time
import xml.etree.ElementTree as ET

ACTIVITY = "org.fossify.home.dikciz.DikcizHomeActivity"
LIST_BUTTON = "All Android apps"
FIRST_APP = "Amber Camera"
HOLD_MS = 400
TOUCH = 0x1002
KEY = 0  # the source atrace prints for injected key events
LINE = re.compile(
    r"^\s*(?P<task>.+?)-(?P<tid>\d+)\s+\(\s*(?P<pid>[\d-]+)\)\s+\[\d+\]\s+\S+\s+"
    r"(?P<ts>\d+\.\d+): tracing_mark_write: (?P<mark>.*)$")


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True,
                          text=True).stdout


def shell(command):
    return adb("shell", command, check=False)


def nodes():
    shell("uiautomator dump /sdcard/speed.xml")
    text = shell("cat /sdcard/speed.xml")
    time.sleep(0.5)
    if not text.startswith("<?xml"):
        return []
    found = []
    for node in ET.fromstring(text).iter("node"):
        box = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
        if len(box) == 4:
            found.append((node.get("text", ""), node.get("content-desc", ""),
                          ((box[0] + box[2]) // 2, (box[1] + box[3]) // 2)))
    return found


def point(found, name):
    for text, description, centre in found:
        if name in (text, description) or description.startswith(name + "."):
            return centre
    return None


def home(package):
    """Home of this build in front, nothing open above it."""
    shell(f"am start -n {package}/{ACTIVITY}")
    time.sleep(1.5)
    for _ in range(4):
        found = nodes()
        if point(found, LIST_BUTTON) and not point(found, "Apps"):
            return found
        shell("input keyevent BACK")
        time.sleep(1)
    raise SystemExit(f"{package}: Home not reached")


def first_page(package):
    """Home on its left page (swiping right past the first page does nothing)."""
    home(package)
    shell("input swipe 150 1000 900 1000 200")
    time.sleep(1.5)
    return home(package)


def open_list(package):
    button = point(home(package), LIST_BUTTON)
    shell(f"input tap {button[0]} {button[1]}")
    time.sleep(2.5)


class Trace:
    def __init__(self, text):
        self.frames = {}
        self.events = []
        stacks, names, pending = {}, {}, {}
        draws = []
        for line in text.splitlines():
            match = LINE.match(line)
            if not match:
                continue
            tid, ts, mark = int(match["tid"]), float(match["ts"]), match["mark"]
            kind = mark[:2]
            if kind == "B|":
                _, pid, name = mark.split("|", 2)
                pid = int(pid)
                names[tid] = pid
                entry = {"name": name, "start": ts}
                stack = stacks.setdefault(tid, [])
                if name.startswith("Choreographer#doFrame"):
                    entry["frame"] = {"pid": pid, "id": name.split()[-1],
                                      "start": ts, "layout": False, "end": None}
                    self.frames[(pid, entry["frame"]["id"])] = entry["frame"]
                elif name == "layout":
                    for parent in stack:
                        if "frame" in parent:
                            parent["frame"]["layout"] = True
                elif name.startswith("dispatchInputEvent"):
                    action = re.search(r"ACTION_(\w+)", name)
                    pending[tid] = action[1] if action else "KEY"
                elif name.startswith("deliverInputEvent src="):
                    values = dict(re.findall(r"(\w+)=(\w+)", name))
                    self.events.append({
                        "pid": pid, "source": int(values["src"], 16),
                        "time": int(values["eventTimeNano"]) / 1e9,
                        "delivered": ts, "action": pending.pop(tid, None)})
                stack.append(entry)
            elif kind.startswith("E") and stacks.get(tid):
                entry = stacks[tid].pop()
                if "frame" in entry:
                    entry["frame"]["done"] = ts
                if entry["name"].startswith("DrawFrame"):
                    draws.append((names[tid], entry["name"].split()[-1], ts))
        for pid, frame_id, end in draws:
            frame = self.frames.get((pid, frame_id))
            if frame:
                frame["end"] = max(end, frame["end"] or 0)

    def drawn(self, pid):
        return sorted((f for f in self.frames.values()
                       if f["pid"] == pid and f["end"]), key=lambda f: f["start"])


def traced(action, settle=1.5):
    shell("atrace --async_start -b 65536 input view gfx")
    time.sleep(0.5)
    shell(action)
    time.sleep(settle)
    return Trace(shell("atrace --async_stop"))


def pid_of(package):
    return int(shell(f"pidof {package}").split()[0])


def first_event(trace, source, action=None, pid=None):
    for event in trace.events:
        if event["source"] != source or (pid and event["pid"] != pid):
            continue
        if action is None or event["action"] == action:
            return event
    return None


def ms(seconds):
    return round(seconds * 1000, 1)


def next_frame(frames, after, layout=False):
    for frame in frames:
        if frame["start"] >= after - 0.001 and (frame["layout"] or not layout):
            return frame
    return None


def measure_hold(package, spot, settle):
    pid = pid_of(package)
    trace = traced(f"input swipe {spot[0]} {spot[1]} {spot[0]} {spot[1]} 1000", settle)
    down = first_event(trace, TOUCH, "DOWN", pid)
    reached = down["time"] + HOLD_MS / 1000
    frame = next_frame(trace.drawn(pid), reached, layout=True)
    return ms(frame["end"] - reached) if frame else None


def measure_finger(package, start, end, duration_ms, slop_dp, settle):
    """From the finger move that clears Android's slop to the frame that shows it.

    Nothing may move before the slop is cleared, so the clock starts there.
    """
    pid = pid_of(package)
    density = int(re.findall(r"density: (\d+)", shell("wm density"))[-1]) / 160
    trace = traced(f"input swipe {start[0]} {start[1]} {end[0]} {end[1]} {duration_ms}",
                   settle)
    down = first_event(trace, TOUCH, "DOWN", pid)
    cleared = down["time"] + slop_dp * density / math.dist(start, end) * duration_ms / 1000
    move = next(e for e in trace.events if e["pid"] == pid and e["source"] == TOUCH
                and e["action"] == "MOVE" and e["time"] > cleared)
    frames = [f for f in trace.drawn(pid) if f.get("done", 0) >= move["delivered"]]
    return ms(frames[0]["end"] - move["time"]) if frames else None


def finger(package, samples):
    def add(name, value):
        if value is not None:
            samples.setdefault(name, []).append(value)

    # Finger -> page moves (paging slop, 16 dp).
    first_page(package)
    add("finger_to_page_frame_ms",
        measure_finger(package, (900, 1000), (150, 1000), 300, 16, 1.5))

    # Finger -> list moves (touch slop, 8 dp), swiping up from free space:
    # above the widget where it sits low, below it otherwise.
    first_page(package)
    low = package_uses_low_widget(package)
    start, end = ((540, 800), (540, 150)) if low else ((540, 1500), (540, 400))
    add("finger_to_list_frame_ms", measure_finger(package, start, end, 600, 8, 2.0))


def latency(package, samples):
    def add(name, value):
        if value is not None:
            samples.setdefault(name, []).append(value)

    found = first_page(package)
    pid = pid_of(package)
    button = point(found, LIST_BUTTON)

    # Button -> list, first frame (warm).
    trace = traced(f"input tap {button[0]} {button[1]}", 2.5)
    up = first_event(trace, TOUCH, "UP", pid)
    frame = next_frame(trace.drawn(pid), up["delivered"])
    add("button_to_any_frame_ms", ms(frame["end"] - up["time"]))
    frame = next_frame(trace.drawn(pid), up["delivered"], layout=True)
    add("button_to_list_first_frame_ms", ms(frame["end"] - up["time"]))

    # Letter -> results drawn.
    for letter in "CAMERA":
        trace = traced(f"input keyevent KEYCODE_{letter}", 0.8)
        key = first_event(trace, KEY, "DOWN", pid)
        # New results lay the list out again; a cursor blink does not.
        frame = next_frame(trace.drawn(pid), key["delivered"], layout=True)
        if frame:
            add("letter_to_results_ms", ms(frame["end"] - key["time"]))
            add("letter_frame_work_ms", ms(frame["end"] - frame["start"]))

    # Hold an app in the list -> menu.
    open_list(package)
    spot = point(nodes(), FIRST_APP)
    add("hold_list_app_to_menu_ms", measure_hold(package, spot, 1.0))

    # Hold free space on Home -> menu. Above or below the widget, per layout.
    home(package)
    free = (540, 450) if package_uses_low_widget(package) else (540, 1300)
    add("hold_free_space_to_menu_ms", measure_hold(package, free, 1.0))

    # Back from the list -> Home drawn.
    open_list(package)
    trace = traced("input keyevent BACK", 2.0)
    key = first_event(trace, KEY, "DOWN", pid)
    burst = [f for f in trace.drawn(pid) if key["time"] <= f["start"] <= key["time"] + 1.5]
    if burst:
        add("back_from_list_first_frame_ms", ms(burst[0]["end"] - key["time"]))
        add("back_from_list_last_frame_ms", ms(burst[-1]["end"] - key["time"]))

    finger(package, samples)

    # Back from an app -> Home drawn, this build holding the Home role.
    shell(f"cmd role add-role-holder android.app.role.HOME {package}")
    time.sleep(1)
    first_page(package)
    shell("am start -W -a android.settings.SETTINGS")
    time.sleep(2)
    trace = traced("input keyevent BACK", 2.5)
    key = first_event(trace, KEY, "DOWN")
    burst = [f for f in trace.drawn(pid) if key["time"] <= f["start"] <= key["time"] + 2.0]
    if burst:
        add("back_from_app_first_frame_ms", ms(burst[0]["end"] - key["time"]))
        add("back_from_app_last_frame_ms", ms(burst[-1]["end"] - key["time"]))


LOW_WIDGET = {}


def package_uses_low_widget(package):
    """True where the starter widget sits low, leaving free space at the top."""
    if package not in LOW_WIDGET:
        centre = point(home(package), "Phone")
        LOW_WIDGET[package] = bool(centre) and centre[1] > 800
    return LOW_WIDGET[package]


def gfx(package, gesture):
    shell(f"dumpsys gfxinfo {package} reset")
    gesture()
    time.sleep(1)
    text = shell(f"dumpsys gfxinfo {package}")

    def number(pattern):
        match = re.search(pattern, text)
        return float(match[1]) if match else math.nan

    histogram = re.search(r"HISTOGRAM: (.*)", text)
    frozen = sum(int(count) for bucket, count in
                 re.findall(r"(\d+)ms=(\d+)", histogram[1] if histogram else "")
                 if int(bucket) >= 700)
    return {
        "frames": number(r"Total frames rendered: (\d+)"),
        "janky_percent": number(r"Janky frames: \d+ \(([\d.]+)%\)"),
        "p50_ms": number(r"50th percentile: (\d+)ms"),
        "p90_ms": number(r"90th percentile: (\d+)ms"),
        "p95_ms": number(r"95th percentile: (\d+)ms"),
        "frozen_700ms": frozen,
    }


def frames(package, samples):
    def add(name, values):
        for key, value in values.items():
            samples.setdefault(f"{name}.{key}", []).append(value)

    button = point(first_page(package), LIST_BUTTON)

    def open_close():
        for _ in range(4):
            shell(f"input tap {button[0]} {button[1]}")
            time.sleep(1.5)
            shell("input keyevent BACK")
            time.sleep(1.0)

    def swipe_pages():
        for _ in range(4):
            shell("input swipe 900 1000 150 1000 250")
            time.sleep(0.8)
            shell("input swipe 150 1000 900 1000 250")
            time.sleep(0.8)

    def scroll():
        for _ in range(5):
            shell("input swipe 540 1500 540 500 150")
            time.sleep(0.8)
        for _ in range(5):
            shell("input swipe 540 600 540 1500 150")
            time.sleep(0.8)

    def drag():
        spot = point(home(package), "Phone")
        x, y = spot
        toward_middle = -1 if y > 960 else 1
        steps = [f"input motionevent DOWN {x} {y}", "sleep 0.8"]
        path = list(range(0, 401, 20))
        for offset in path + path[::-1]:
            steps.append(f"input motionevent MOVE {x + offset} {y + toward_middle * offset}")
        steps.append(f"input motionevent UP {x} {y}")
        shell("; ".join(steps))
        time.sleep(1)
        shell("input keyevent BACK")

    add("open_list", gfx(package, open_close))
    first_page(package)
    add("swipe_page", gfx(package, swipe_pages))
    open_list(package)
    add("scroll_list", gfx(package, scroll))
    first_page(package)
    add("drag", gfx(package, drag))


def cold(package, samples):
    shell(f"am force-stop {package}")
    time.sleep(2)
    text = shell(f"am start -W -n {package}/{ACTIVITY}")
    assert "COLD" in text, text
    samples.setdefault("cold_start_total_ms", []).append(
        int(re.search(r"TotalTime: (\d+)", text)[1]))


def memory(package, samples):
    shell(f"am force-stop {package}")
    time.sleep(2)
    first_page(package)
    open_list(package)
    shell("; ".join(["input swipe 540 1600 540 300 80; sleep 0.4"] * 60))
    time.sleep(1)
    samples.setdefault("memory_last_app_seen", []).append(
        int(any(text.startswith("Zephyr") for text, _, _ in nodes())))
    shell("; ".join(["input swipe 540 500 540 1600 80; sleep 0.4"] * 60))
    time.sleep(3)
    text = shell(f"dumpsys meminfo {package}")
    for name, pattern in (
            ("memory_total_pss_kb", r"TOTAL PSS:\s+(\d+)"),
            ("memory_java_heap_kb", r"Java Heap:\s+(\d+)"),
            ("memory_native_heap_kb", r"Native Heap:\s+(\d+)"),
            ("memory_graphics_kb", r"Graphics:\s+(\d+)")):
        match = re.search(pattern, text)
        if match:
            samples.setdefault(name, []).append(int(match[1]))


def percentile(values, share):
    ordered = sorted(values)
    return ordered[max(0, math.ceil(share * len(ordered)) - 1)]


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--build", action="append", required=True,
                        help="label=package, repeatable")
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--runs", type=int, default=5)
    parser.add_argument("--only", default="latency,frames,cold,memory")
    parser.add_argument("--allow-device-changes", action="store_true",
                        help="run on a real phone")
    options = parser.parse_args()
    emulator = shell("getprop ro.boot.qemu").strip() == "1"
    if not emulator and not options.allow_device_changes:
        raise SystemExit("not an emulator; see --allow-device-changes")
    builds = dict(entry.split("=", 1) for entry in options.build)
    options.out.mkdir(parents=True, exist_ok=True)
    groups = {"latency": latency, "finger": finger, "frames": frames,
              "cold": cold, "memory": memory}
    results = {label: {} for label in builds}
    target = options.out / f"speed-{options.only.replace(',', '-')}.json"
    # No on-screen keyboard: it is another app's drawing, and builds differ in
    # whether one Back closes it alone. Typed letters still reach the search.
    keyboards = sorted({line.split("/")[0] for line in shell("ime list -a -s").split()})
    owners = shell("cmd role get-role-holders android.app.role.HOME").split()
    try:
        for keyboard in keyboards:
            shell(f"pm disable-user --user 0 {keyboard}")
        for name in options.only.split(","):
            for run in range(options.runs):
                for label, package in builds.items():
                    try:
                        groups[name](package, results[label])
                    except (SystemExit, Exception) as error:  # record, keep going
                        print(f"{name} run {run} {label}: FAILED {error!r}", flush=True)
                    for other in builds.values():
                        shell(f"am force-stop {other}")
                    print(f"{name} run {run} {label} done", flush=True)
                    target.write_text(json.dumps(results, indent=1))
    finally:
        for keyboard in keyboards:
            shell(f"pm enable {keyboard}")
        for owner in owners:
            shell(f"cmd role add-role-holder android.app.role.HOME {owner}")
    for label, samples in results.items():
        for metric, values in samples.items():
            print(f"{label:5} {metric:36} n={len(values):2} "
                  f"median={statistics.median(values):g} "
                  f"p95={percentile(values, 0.95):g} values={values}")


if __name__ == "__main__":
    main()
