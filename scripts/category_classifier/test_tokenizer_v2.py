#!/usr/bin/env python3
"""CL-7 tokenizer tests + parity fixture currency."""
import json
import pathlib
import unittest

import generate_tokenizer_parity
from tokenizer_v2 import (
    DEFAULT_MORPHEMES, cjk_features, main_act_features,
    row_features_v2, split_morphemes, tokens,
)


class TokenizerTest(unittest.TestCase):
    def test_glued_compounds(self):
        self.assertEqual(
            split_morphemes("myexpenses", DEFAULT_MORPHEMES),
            ["expenses"])
        self.assertEqual(
            split_morphemes("pocketcasts", DEFAULT_MORPHEMES),
            ["pocket", "casts"])

    def test_unicode_tokens(self):
        self.assertEqual(tokens("Банк Онлайн"), {"банк", "онлайн"})
        self.assertEqual(tokens("Ｗｅａｔｈｅｒ"), {"weather"})
        self.assertIn("cjk:銀行", cjk_features("銀行アプリ"))
        self.assertIn("cjk:天気", cjk_features("天気予報"))

    def test_main_act(self):
        self.assertEqual(
            main_act_features(
                "com.x", "com.x.PdfViewerActivity"),
            {"main_act:pdf", "main_act:viewer"})
        self.assertEqual(
            main_act_features("com.x", "com.x.MainActivity"),
            set())

    def test_parity_fixture_current(self):
        committed = json.loads(
            generate_tokenizer_parity.FIXTURE.read_text(
                encoding="utf-8"))
        self.assertEqual(committed, generate_tokenizer_parity.build())
        self.assertGreaterEqual(len(committed["cases"]), 100)


if __name__ == "__main__":
    unittest.main()
