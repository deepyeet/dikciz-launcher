---
title: "Discovery capture runbook"
description: "Post-install live capture of MCP tool and grant discovery from the installed release build, audited against the expected delta before regenerating references."
permalink: /discovery-capture-runbook/
---

# Discovery capture runbook

This runbook closes the expected discovery delta after a release is installed on a phone. It is a procedure only: nothing here is captured, regenerated or emptied until the steps run against the installed build.

> **Anti-fake rule.** The JVM synthetic dump (`-Ddikciz.docsDiscoveryDir=.testing`) and hand-editing `.testing/mcp-command-discovery.json`, `.testing/remote-grant-discovery.json`, `docs/command-reference.md` or `docs/token-permissions.md` are prohibited for closing the expected delta. The synthetic dump is for offline generator unit-testing only. The only valid capture is a live one from the installed signed release APK (`io.github.deepyeet.frecency` for the moved app, or `eu.psyb0t.dikciz.launcher` for a pre-move release; never a `.debug` package), verified in step 1. A rehearsal against a debug build on the emulator writes to a scratch folder, never to `.testing/`, and proves only the output shapes in step 2.

The current expected delta lives in `EXPECTED-DISCOVERY-DELTA.md` at the repository root, with its machine-checked form in `app/src/testDikcizDebug/resources/expected-discovery-delta-v1.json`. Read both before starting; the counts and rows there are the audit target, not this page. For the current delta the capture baseline is 195 tools / 350 registry cells and the expected capture is 196 tools / 355 registry cells.

## Step 1: pre-capture identity check

Connect to the phone through the owner-approved route only (loopback port forward or the private network listener), with a full-owner credential. Put the credential in `FRECENCY_REMOTE_BEARER_TOKEN` and never print it. With `H` and `P` as the approved host and MCP port:

```bash
python3 scripts/frecency-control.py mcp frecency_device_info --host "$H" --port "$P"
```

Verify in the answer's `structuredContent.application`:

- `packageName` is the release package being captured: `io.github.deepyeet.frecency` after the move, `eu.psyb0t.dikciz.launcher` before it (a `.debug` suffix means the wrong build; stop).
- `versionName` is the release being captured, whatever that release is. Record it, with the repository commit the capture will be audited against. There is no fixed version in this runbook: if the installed version is not the release whose delta is being closed, stop.

A capture from the wrong build is worse than no capture.

## Step 2: capture live discovery

Capture both artifacts from the same installed build, in the same window, in one sitting:

```bash
python3 scripts/frecency-control.py mcp-tools --host "$H" --port "$P" \
  > .testing/mcp-command-discovery.json
python3 scripts/frecency-control.py mcp frecency_remote_tokens \
  --arguments '{"action":"catalog"}' --host "$H" --port "$P" \
  > .testing/remote-grant-catalog-raw.json
python3 -c "import json; raw = json.load(open('.testing/remote-grant-catalog-raw.json')); json.dump({'permissions': raw['structuredContent']['permissions']}, open('.testing/remote-grant-discovery.json', 'w'))"
```

The first file is the `tools/list` result, in the `{"tools": [...]}` shape `scripts/generate-frecency-command-reference.py` reads (extra result keys are ignored). The catalog answer carries its list under `structuredContent.permissions`; the extraction above is the only transformation, producing the `{"permissions": [...]}` shape `scripts/generate-frecency-permission-reference.py` reads. Delete `.testing/remote-grant-catalog-raw.json` once the extraction succeeds.

Both files must come from the same build in the same window. If the window closes before both are captured, delete both and take both again next time. Never keep half a capture and never edit either file by hand afterwards. If a capture looks wrong, re-capture it.

## Step 3: audit against List A

Diff the capture against the previous captured baseline and review it strictly against List A of `EXPECTED-DISCOVERY-DELTA.md`:

- Tool count goes 195 to 196, the sole new tool being `frecency_find_act`; registry cells go 350 to 355.
- Every List A row (new tool, input fields, changed descriptions) appears in the diff.
- Zero unlisted or missing List A differences. Any extra or missing List A difference is a blocking finding: stop, record it, and do not regenerate references from this capture.
- List B answer-only items appearing in answers are expected and are not capture deviations.

## Step 4: regenerate derived documents

Only after a clean List A audit:

```bash
make dikciz-command-docs
make dikciz-permission-docs
python3 scripts/generate-frecency-search.py
python3 scripts/generate-frecency-search.py --check
```

These update `docs/command-reference.md`, `docs/token-permissions.md` and the packaged search corpus from the capture. Verify `tests/security/snapshot.json` still matches `scripts/generate-security-snapshot.py`; a mismatch is a finding, not something to hand-edit away.

## Step 5: empty the expected delta and verify

- Record the new capture baseline commit in `EXPECTED-DISCOVERY-DELTA.md` and `expected-discovery-delta-v1.json`; empty `tools`, `commandTypes`, `fields`, `descriptions`, `answerOnly` and `units`, and set both `capture` and `expected` to 196 tools and 355 registry cells.
- Update the test constants that pin the old baseline in `tests/command_reference/test_security_snapshot.py`: the documented tool count and `capture.tools` become 196, `capture.registryCells` becomes 355, and the module docstring's captured counts become 196 tools / 355 cells. The `expected` assertions (196 tools, 355 cells) already match.
- Correct the README tool count from 195 to 196.
- Run `python3 -m pytest -q tests/command_reference tests/search` and the full native gate `PYTHON=/home/muse/venv-gate/bin/python make test-tooling-native`.
- Review the regenerated references as a reader would: the new tool, its fields and the changed descriptions must be present and accurate.

## Step 6: same-sitting live checks

The same post-install sitting closes the owed live checks against the installed build. These may finish in a later window; only steps 1 to 3 must share one.

- List the limited tokens by name and grant, for the token review. Never print a credential.
- Tasker: `frecency_tasker_run` on a harmless task, such as one that flashes "hi": `receivers` is at least 1 and the owner sees it run (not `tasker_no_receiver`). Then `frecency_tasker_list`: `globalsSource` is `varlist`. A failure here does not invalidate the discovery capture, but it stays an open finding until fixed and re-verified on the phone.
- Read `frecency_frecency_explain` and keep only its totals, as the first predictive-ranking reading.
