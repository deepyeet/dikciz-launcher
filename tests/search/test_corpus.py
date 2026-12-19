"""Behavioral tests for the documentation corpus generator."""

import importlib.util
import json
from pathlib import Path
import subprocess
import sys

import pytest

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/generate-frecency-search.py"
spec = importlib.util.spec_from_file_location("search_corpus", SCRIPT)
corpus = importlib.util.module_from_spec(spec)
spec.loader.exec_module(corpus)


def test_packaged_corpus_matches_current_documentation():
    expected = corpus.build()
    assert json.loads(corpus.OUTPUT.read_text()) == expected
    assert len(expected) > 54
    assert len({document["id"] for document in expected}) == len(expected)
    assert all(document["text"] and document["uri"].startswith("frecency://docs/") for document in expected)
    assert all(len(document["text"]) <= corpus.MAXIMUM_SECTION for document in expected)
    assert any("library/command-reference/" in document["id"] for document in expected)
    assert any("library/token-permissions/" in document["id"] for document in expected)
    assert any("library/javascript-api/" in document["id"] for document in expected)
    assert not any("library/lua-api/" in document["id"] for document in expected)


def test_corpus_preserves_code_and_splits_headings_deterministically(tmp_path):
    assets = tmp_path / "app/src/dikciz/assets"
    (assets / "search").mkdir(parents=True)
    (assets / "mcp/guides").mkdir(parents=True)
    (tmp_path / "docs").mkdir()
    (assets / "search/aliases.json").write_text(json.dumps({"guides/example": "example aliases"}))
    (assets / "mcp/guides/example.md").write_text("# Example\n\nA short guide.")
    source = "# Manual\n\n## First\n\n```xml\n<permission name=\"example\" />\n```\n\n## Second\n\n" + "long text " * 3000
    (tmp_path / "docs/manual.md").write_text(source)
    (tmp_path / "docs/command-reference.md").write_text("# Included command schemas")
    first = corpus.build(tmp_path)
    assert first == corpus.build(tmp_path)
    assert first[0]["aliases"] == "example aliases"
    assert any('<permission name="example" />' in document["text"] for document in first)
    assert any("Second" in document["title"] for document in first)
    assert all(len(document["text"]) <= corpus.MAXIMUM_SECTION for document in first)


def test_check_rejects_stale_output_without_rewriting_it(tmp_path):
    # Run the generator in a minimal separate checkout so the real asset stays untouched.
    (tmp_path / "scripts").mkdir()
    target = tmp_path / "app/src/dikciz/assets/search"
    target.mkdir(parents=True)
    (tmp_path / "app/src/dikciz/assets/mcp").mkdir()
    (tmp_path / "docs").mkdir()
    (tmp_path / ".testing").mkdir()
    (target / "aliases.json").write_text("{}")
    (target / "documentation.json").write_text("[]")
    (tmp_path / "docs/manual.md").write_text("# Fresh content\n\nA procedure.")
    (tmp_path / "scripts/generate-frecency-search.py").write_text(SCRIPT.read_text())
    (tmp_path / "scripts/frecency-control.py").write_text(
        "import logging\ndef configure_logging(path):\n    logging.basicConfig(level=logging.INFO)\n"
    )
    result = subprocess.run(
        [sys.executable, str(tmp_path / "scripts/generate-frecency-search.py"), "--check"],
        capture_output=True, text=True, timeout=20,
    )
    assert result.returncode != 0 and "Search corpus is stale" in result.stderr
    assert (target / "documentation.json").read_text() == "[]"


def test_gallery_filter_preserves_code_examples():
    source = '<p><img src="picture.png"></p>\n```html\n<a href="example">Link</a>\n<img src="example.png">\n```'
    cleaned = corpus.without_galleries(source)
    assert "picture.png" not in cleaned
    assert '<a href="example">Link</a>' in cleaned
    assert '<img src="example.png">' in cleaned



def test_packaged_guide_size_uses_utf8_bytes(tmp_path):
    assets = tmp_path / "app/src/dikciz/assets"
    search = assets / "search"
    search.mkdir(parents=True)
    (search / "aliases.json").write_text("{}")
    guides = assets / "mcp/guides"
    guides.mkdir(parents=True)
    guide = guides / "example.md"
    exact_fit = "é" * (corpus.MAXIMUM_PACKAGED_GUIDE_BYTES // 2)
    guide.write_text(exact_fit, encoding="utf-8")
    assert corpus.build(tmp_path)[0]["text"] == exact_fit
    guide.write_text(exact_fit + "x", encoding="utf-8")
    with pytest.raises(ValueError, match="Packaged MCP guide guides/example"):
        corpus.build(tmp_path)
