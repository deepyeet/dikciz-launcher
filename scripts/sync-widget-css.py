#!/usr/bin/env python3
"""Concatenate the shared widget card core + per-package delta
into each bundled package's style.css.

Source of truth: app/src/dikciz/assets/widget-library/_shared/
(card.css + <package>.css). Run after editing either; a unit
test (DikcizBundledWidgetChromeTest) fails if a shipped
style.css differs from core + delta.
"""
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
LIBRARY = ROOT / "app/src/dikciz/assets/widget-library"
SHARED = LIBRARY / "_shared"
# A package listed here ships the shared core, whose `.card` paints
# nothing: the launcher's native frame is its only frame.
# command-deck, home-dashboard, quick-apps and quick-note are
# deliberately not listed. Their hand-written style.css keeps an
# inner card per `.card` section (command-deck and home-dashboard
# stack several in one widget).
PACKAGES = [
    "agenda", "clock-alarm", "frecency-apps",
    "device-status", "contacts-quick", "notifications-important",
    "weather", "muse-status",
]


def expected(package: str) -> str:
    core = (SHARED / "card.css").read_text()
    delta = (SHARED / f"{package}.css").read_text()
    return core.rstrip("\n") + "\n" + delta


def main() -> int:
    check = "--check" in sys.argv
    drift = []
    for package in PACKAGES:
        target = LIBRARY / package / "style.css"
        want = expected(package)
        if check:
            if not target.exists() or target.read_text() != want:
                drift.append(package)
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(want)
            print(f"wrote {target.relative_to(ROOT)}")
    if drift:
        print("style.css drift:", ", ".join(drift), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
