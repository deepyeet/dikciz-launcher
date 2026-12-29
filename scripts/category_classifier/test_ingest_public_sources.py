#!/usr/bin/env python3
"""CL-2 ingest: deterministic replay, offline, no prose."""
import hashlib
import json
import pathlib
import subprocess
import sys
import tempfile

HERE = pathlib.Path(__file__).parent
SCRIPT = HERE / "ingest_public_sources.py"


def _sparql(rows):
    return json.dumps({"results": {"bindings": rows}})


def _binding(**values):
    return {key: {"value": value}
            for key, value in values.items()}


def write_sources(directory):
    directory.mkdir(parents=True)
    (directory / "s1-fdroid-index-v2.json").write_text(json.dumps({
        "packages": {
            "org.example.notes": {
                "metadata": {
                    "name": {"en-US": "Example Notes",
                             "zh-CN": "示例笔记"},
                    "summary": {"en-US": "Take notes and lists"},
                    "categories": ["Note"],
                    "license": "GPL-3.0",
                },
                "versions": {"1": {
                    "added": 1,
                    "manifest": {"usesPermission": [
                        {"name": "android.permission.CAMERA"},
                        {"name": "android.permission.INTERNET"},
                    ]},
                }},
            },
        },
    }))
    item = "http://www.wikidata.org/entity/Q1"
    (directory / "s2-wikidata-packages.json").write_text(_sparql([
        _binding(item=item, pkgPlay="com.example.chat",
                 sitelinks="42"),
    ]))
    (directory / "s2-wikidata-labels.json").write_text(_sparql([
        _binding(item=item, lang="en", label="Example Chat"),
        _binding(item=item, lang="ja", label="例チャット"),
    ]))
    (directory / "s2-wikidata-types.json").write_text(_sparql([
        _binding(item=item,
                 prop="http://www.wikidata.org/prop/direct/P31",
                 value="http://www.wikidata.org/entity/Q2",
                 valueLabel="instant messaging client"),
    ]))
    (directory / "s3-lawnicons-appfilter.xml").write_text(
        '<resources><item component="ComponentInfo{'
        'com.example.chat/com.example.chat.MainActivity}" '
        'name="Example Chat"/></resources>')
    (directory / "s4-arcticons-appfilter.xml").write_text(
        "<resources/>")
    (directory / "s5-uadng-uad_lists.json").write_text(json.dumps({
        "com.example.bloat": {
            "list": "Oem", "description": "raw prose here",
            "labels": [], "removal": "Recommended",
        },
    }))


def run(sources, out):
    return subprocess.run(
        [sys.executable, str(SCRIPT),
         "--sources-dir", str(sources), "--out-dir", str(out)],
        capture_output=True, text=True)


def digest_tree(directory):
    return {
        path.name: hashlib.sha256(path.read_bytes()).hexdigest()
        for path in sorted(directory.iterdir())
    }


def main():
    # No network surface in the ingest script.
    text = SCRIPT.read_text(encoding="utf-8")
    for banned in ("urllib", "socket", "requests", "http.client"):
        assert banned not in text, banned
    with tempfile.TemporaryDirectory() as tmp:
        tmp = pathlib.Path(tmp)
        sources = tmp / "sources"
        write_sources(sources)
        first, second = tmp / "out1", tmp / "out2"
        for out in (first, second):
            result = run(sources, out)
            assert result.returncode == 0, result.stderr
        assert digest_tree(first) == digest_tree(second), \
            "ingest replay not deterministic"
        fdroid = json.loads(
            (first / "fdroid.json").read_text())["rows"]
        assert fdroid[0]["domain"] == "notes_tasks"
        assert fdroid[0]["permissions"] == ["CAMERA"]
        assert "summary" not in fdroid[0]
        wikidata = json.loads(
            (first / "wikidata.json").read_text())["rows"]
        assert wikidata[0]["domain"] == "messaging"
        uad = (first / "uad.json").read_text()
        assert "raw prose" not in uad
        weights = json.loads(
            (first / "s2-icon-bucket-weights.json").read_text())
        assert weights["bucketCounts"] == {"Communication": 1}
        manifest = json.loads(
            (first / "source-manifest.json").read_text())
        assert manifest["sources"]["S3-lawnicons"]["pinMatches"] \
            is False  # synthetic fixture, pin recorded honestly
        # Refuses output inside the repo.
        repo_out = HERE.parents[1] / "ingest-out-test"
        result = run(sources, repo_out)
        assert result.returncode == 2
        assert not repo_out.exists()
    print("ingest-public-sources test OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
