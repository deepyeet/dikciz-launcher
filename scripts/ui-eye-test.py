#!/usr/bin/env python3
"""PL-0.4 eye test: can the picture reviewer see faults?

Generates 16 pictures from the PL-0.3 goldens: 12 with one
planted fault each (cut text, overlap, wrong colour, shifted
icon, missing mark, low contrast, tiny target, duplicate
label, off-window, ellipsis, wrong alignment, dimmed row)
and 4 clean. The answer key is written separately and must
not be shown to the reviewer. Pass: at least 10 of 12 found,
at most 1 false alarm on the clean four. If Spark fails,
Sonnet 5.6 high looks at all pictures (plan section 4, 0.4).

Usage: scripts/ui-eye-test.py [goldens-dir] [out-dir]
"""
import json
import sys
from pathlib import Path

from PIL import Image, ImageDraw

GOLDENS = Path(sys.argv[1] if len(sys.argv) > 1 else "app/src/testDikciz/goldens")
OUT = Path(sys.argv[2] if len(sys.argv) > 2 else "app/src/testDikciz/resources/eye-test")

SOURCES = [
    "01-home-new", "10-menu-home-4shortcuts", "17-drawer-grid",
    "33-settings-root", "07-home-taskbar-reasons", "24-frequent",
    "30-folder-open", "39-welcome", "43-kit-parts", "19-drawer-results",
    "25-category-widget", "44-kit-overlays",
]
CLEAN = ["02-home-packed", "18-drawer-list", "34-settings-home-grid", "42-backup-list"]
FAULTS = [
    "cut text at right edge",
    "overlapping text block",
    "wrong colour panel",
    "shifted icon row",
    "missing mark (blank tile)",
    "low contrast text",
    "tiny touch target",
    "duplicate label",
    "content off window edge",
    "ellipsis truncation",
    "misaligned row",
    "dimmed unreadable row",
]


def plant(image: Image.Image, fault: int) -> Image.Image:
    img = image.convert("RGB").copy()
    draw = ImageDraw.Draw(img, "RGBA")
    w, h = img.size
    if fault == 0:  # cut text: white bar over right edge of a text line
        draw.rectangle([w - 90, 120, w, 170], fill=(20, 20, 20))
        draw.text((w - 84, 132), "Aurora Not", fill=(255, 255, 255))
    elif fault == 1:  # overlap
        draw.rectangle([60, 300, 420, 360], fill=(32, 36, 30))
        draw.text((76, 316), "Overlapping invented text", fill=(255, 255, 255))
        draw.text((76, 330), "Second line on top", fill=(246, 200, 95))
    elif fault == 2:  # wrong colour
        draw.rectangle([0, h - 220, w, h], fill=(180, 30, 90))
    elif fault == 3:  # shifted icon row
        strip = img.crop((0, 200, w, 290))
        img.paste(strip, (36, 200))
    elif fault == 4:  # missing mark
        draw.rectangle([70, 210, 170, 310], fill=(14, 21, 29))
    elif fault == 5:  # low contrast
        draw.rectangle([40, 420, w - 40, 490], fill=(24, 26, 22))
        draw.text((60, 442), "Barely readable invented label", fill=(44, 47, 40))
    elif fault == 6:  # tiny target
        draw.ellipse([w - 44, 60, w - 24, 80], fill=(246, 200, 95))
        draw.text((w - 150, 58), "Tap", fill=(255, 255, 255))
    elif fault == 7:  # duplicate label
        draw.rectangle([40, 520, w - 40, 600], fill=(32, 36, 30))
        draw.text((60, 536), "Aurora Notes", fill=(255, 255, 255))
        draw.text((60, 566), "Aurora Notes", fill=(255, 255, 255))
    elif fault == 8:  # off window
        strip = img.crop((0, 0, w, h))
        img.paste(strip, (-70, 0))
        draw.rectangle([w - 70, 0, w, h], fill=(0, 0, 0))
    elif fault == 9:  # ellipsis
        draw.rectangle([40, 640, w - 40, 710], fill=(32, 36, 30))
        draw.text((60, 662), "Pinnacle Gym and Wellness Cen…", fill=(255, 255, 255))
    elif fault == 10:  # misaligned row
        strip = img.crop((0, 760, w, 850))
        img.paste(strip, (0, 786))
    elif fault == 11:  # dimmed row
        draw.rectangle([0, 860, w, 960], fill=(0, 0, 0, 190))
    return img


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    key = {}
    order = []
    for i, (source, fault) in enumerate(zip(SOURCES, FAULTS)):
        image = Image.open(GOLDENS / f"{source}.png")
        name = f"eye-{i + 1:02d}.png"
        plant(image, i).save(OUT / name)
        key[name] = fault
        order.append(name)
    for j, source in enumerate(CLEAN):
        image = Image.open(GOLDENS / f"{source}.png").convert("RGB")
        name = f"eye-{13 + j:02d}.png"
        image.save(OUT / name)
        key[name] = "clean"
        order.append(name)
    # Deterministic shuffle so faults are not first.
    order = [order[i] for i in (3, 12, 0, 7, 14, 1, 9, 4, 15, 2, 11, 5, 13, 8, 6, 10)]
    (OUT / "answer-key.json").write_text(
        json.dumps({"order": order, "key": key}, indent=2) + "\n"
    )
    print(f"wrote {len(order)} eye-test pictures to {OUT}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
