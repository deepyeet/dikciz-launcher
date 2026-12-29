#!/usr/bin/env python3
"""CL-5 codec tests: round-trip, fail-closed, density."""
import json
import pathlib
import unittest

from asset_codec_v2 import (
    compact_json, decode_model_features, decode_popular,
    encode_model_v2, encode_popular_v2,
)

ROOT = pathlib.Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/dikciz/assets/categories"


class PopularCodecTest(unittest.TestCase):
    def test_round_trip_shipped(self):
        popular = json.loads(
            (ASSETS / "popular-apps-v1.json").read_text())
        encoded = encode_popular_v2(
            popular["apps"], popular["domains"])
        self.assertEqual(
            decode_popular(encoded), popular["apps"])
        self.assertEqual(
            decode_popular(popular), popular["apps"])

    def test_density_3200_real_packages_fit_64k(self):
        popular = json.loads(
            (ASSETS / "popular-apps-v1.json").read_text())
        domains = popular["domains"]
        apps = dict(popular["apps"])
        rows = []
        for fixture in ("category-dev-cv-v1.json",
                        "category-phone-sets-v1.json"):
            rows += json.loads((
                ROOT / "app/src/testDikcizDebug/resources"
                / fixture).read_text())["rows"]
        for row in rows:
            apps.setdefault(
                row["packageName"], domains.index(row["domain"]))
        self.assertGreaterEqual(len(apps), 3200)
        # All >= 3,200 real packages, not a chosen subset.
        encoded = encode_popular_v2(apps, domains)
        size = len(compact_json(encoded))
        self.assertLessEqual(size, 64 * 1024)
        self.assertEqual(decode_popular(encoded), apps)

    def test_malformed_fails_closed(self):
        domains = ["a", "b"]
        for document in (
            {"version": 3, "domains": domains, "byDomain": []},
            {"version": 2, "domains": domains,
             "byDomain": ["0com.x"]},
            {"version": 2, "domains": domains,
             "byDomain": ["5com.x", ""]},
            {"version": 2, "domains": domains,
             "byDomain": ["0com.x|0com.x", ""]},
            {"version": 2, "domains": domains,
             "byDomain": ["0com.x", "0com.x"]},
            {"version": 2, "domains": domains,
             "byDomain": ["0com.z|0com.a", ""]},
        ):
            with self.assertRaises((ValueError, KeyError)):
                decode_popular(document)


class ModelCodecTest(unittest.TestCase):
    def test_round_trip_shipped_and_smaller(self):
        model = json.loads(
            (ASSETS / "classifier-model-v1.json").read_text())
        encoded = encode_model_v2(model)
        self.assertEqual(
            decode_model_features(encoded),
            decode_model_features(model))
        self.assertLess(
            len(compact_json(encoded)),
            len(compact_json(model)))

    def test_malformed_fails_closed(self):
        base = {"version": 2, "domains": ["a", "b"]}
        for features in (
            {"pkg:x": [0]},
            {"pkg:x": [2, 10]},
            {"pkg:x": [0, 10, 0, 20]},
            {"pkg:x": [0, 40000]},
        ):
            with self.assertRaises(ValueError):
                decode_model_features({**base, "features": features})


if __name__ == "__main__":
    unittest.main()
