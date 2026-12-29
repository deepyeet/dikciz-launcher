#!/usr/bin/env python3
"""CL-3 rubric annotator + kappa audit unit checks."""
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).parent))
from audit_taxonomy_kappa import kappa  # noqa: E402
from rubric_annotator import annotate  # noqa: E402


def main():
    cases = [
        ("com.discord", "Discord", "messaging"),
        ("org.ligi.passandroid", "PassAndroid",
         "transit_rideshare"),
        ("me.hackerchick.catima", "Catima — Loyalty Card Wallet",
         "groceries_deals"),
        ("com.example.notes", "Example Notes", "notes_tasks"),
        ("com.example.weather", "Weather", "device_tools"),
        ("com.example.opera", "Operator", None),
        ("com.example.zzz", "Zzz", None),
    ]
    for package, name, expected in cases:
        actual = annotate(package, name)
        assert actual == expected, (package, name, actual)
    observed, value = kappa([("a", "a"), ("a", "b"),
                             ("b", "b"), ("b", "b")])
    assert observed == 0.75
    assert abs(value - 0.5) < 1e-9, value
    print("rubric-annotator test OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
