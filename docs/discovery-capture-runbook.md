---
title: "Discovery capture runbook"
description: "Post-install live capture of MCP tool and grant discovery from the installed release build, audited against the expected delta before regenerating references."
permalink: /discovery-capture-runbook/
---

# Discovery capture runbook

This runbook closes the expected discovery delta after a release is installed on a phone. It is a procedure only: nothing here is captured, regenerated or emptied until the steps run against the installed build.

> **Anti-fake rule.** The JVM synthetic dump (`-Ddikciz.docsDiscoveryDir=.testing`) and hand-editing `.testing/mcp-command-discovery.json`, `.testing/remote-grant-discovery.json`, `docs/command-reference.md` or `docs/token-permissions.md` are prohibited for closing the expected delta. The synthetic dump is for offline generator unit-testing only. The only valid capture is a live one from the installed signed release APK (`eu.psyb0t.dikciz.launcher`, not the `.debug` package), verified in step 1.

The current expected delta lives in `EXPECTED-DISCOVERY-DELTA.md` at the repository root, with its machine-checked form in `app/src/testDikcizDebug/resources/expected-discovery-delta-v1.json`. Read both before starting; the counts and rows there are the audit target, not this page.

## Step 1: pre-capture identity check

Connect to the phone through the owner-approved route only (loopback port forward or the private network listener), with owner-level access. Call `frecency_device_info` and verify:

- `application.packageName` is `eu.psyb0t.dikciz.launcher` (a `.debug` suffix means the wrong build; stop).
- `application.versionName` is the release being captured (`0.119.0` for the current delta).

Record the installed version and the repository commit the capture will be audited against. If either check fails, stop: a capture from the wrong build is worse than no capture.

## Step 2: capture live discovery

Capture both artifacts from the same installed build, in one sitting:

- Owner-level MCP `tools/list` into `.testing/mcp-command-discovery.json`, for example `python3 scripts/frecency-control.py mcp-tools` with the connection arguments for the approved route, saved in the `{"tools": [...]}` shape the generators read.
- The live remote grant catalogue (the token-admin `catalog` answer's `permissions` list) into `.testing/remote-grant-discovery.json` in the `{"permissions": [...]}` shape.

Do not edit either file by hand afterwards. If a capture looks wrong, re-capture it.

## Step 3: audit against List A

Diff the capture against the previous captured baseline and review it strictly against List A of `EXPECTED-DISCOVERY-DELTA.md`:

- Tool count goes 195 to 196, the sole new tool being `frecency_find_act`; registry cells go 350 to 354.
- Every List A row (new tool, input fields, changed descriptions, including the `frecency_appearance_get`/`frecency_appearance_set` `backBehavior` answer row recorded in List B) appears in the diff.
- Zero unlisted List A differences. Any extra or missing List A difference is a blocking finding: stop, record it, and do not regenerate references from this capture.
- List B answer-only items appearing in answers are expected and are not capture deviations.

## Step 4: regenerate derived documents

Only after a clean List A audit:

```bash
make dikciz-command-docs
make dikciz-permission-docs
python3 scripts/generate-frecency-search.py
```

These update `docs/command-reference.md`, `docs/token-permissions.md` and the packaged search corpus from the capture. Verify `tests/security/snapshot.json` still matches `scripts/generate-security-snapshot.py`; a mismatch is a finding, not something to hand-edit away.

## Step 5: empty the expected delta and verify

- Record the new capture baseline commit in `EXPECTED-DISCOVERY-DELTA.md` and `expected-discovery-delta-v1.json`; empty `tools`, `commandTypes`, `fields`, `descriptions` and `units`, and set `capture.tools` to 196 and `capture.registryCells` to 354.
- Run `python3 -m pytest -q tests/command_reference tests/search` and the full native gate `make test-tooling-native`.
- Review the regenerated references as a reader would: the new tool, its fields and the changed descriptions must be present and accurate.

## Step 6: Tasker live verification

The same post-install sitting closes the owed Tasker check against the installed Tasker build:

- `frecency_tasker_run` on a harmless task: `receivers` is at least 1 and the task actually runs (not `tasker_no_receiver`).
- `frecency_tasker_list`: `globalsSource` is `varlist` and the global names are non-empty when Tasker has globals defined.

Record both answers with the capture. A failure here does not invalidate the discovery capture, but it stays an open finding until fixed and re-verified on the phone.
