#!/usr/bin/env python3
"""CL-0 Python/Kotlin developer-prefix parity vectors."""
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from build_real_corpus import (  # noqa: E402
    MEGA_VENDORS, developer_group, developer_prefix,
)
from train_category_classifier import (  # noqa: E402
    MEGA_VENDORS as TRAIN_MEGA_VENDORS,
)


def main():
    fixture = json.loads((
        ROOT / "app/src/testDikcizDebug/resources"
        / "developer-prefix-vectors-v1.json"
    ).read_text(encoding="utf-8"))
    assert set(fixture["megaVendors"]) == MEGA_VENDORS
    assert set(TRAIN_MEGA_VENDORS) == MEGA_VENDORS
    assert len(MEGA_VENDORS) == 36
    vectors = fixture["vectors"]
    assert len(vectors) >= 60
    for row in vectors:
        actual = developer_prefix(row["packageName"])
        assert actual == row["developerPrefix"], row
    # Grouping fallback keeps publishers together without
    # collapsing unrelated hosting users.
    assert developer_group("com.google.android.gm") == \
        "com.google.android"
    assert developer_group("io.github.alice.notes") == \
        "io.github.alice"
    assert developer_group("io.github.bob.notes") == \
        "io.github.bob"
    assert developer_group("uk.co.example") == "uk.co.example"
    print(f"developer-prefix parity OK: {len(vectors)} vectors")
    return 0


if __name__ == "__main__":
    sys.exit(main())
