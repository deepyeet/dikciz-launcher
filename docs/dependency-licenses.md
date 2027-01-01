---
title: "Dependency licenses"
description: "Review the licenses and terms of the dependencies and vendored projects bundled with Frecency."
permalink: /dependency-licenses/
nav_order: 1
parent: "Source development"
---

# Dependency licenses

Frecency source retains its project license. Google ML Kit is
not bundled: the ML Kit and Health Connect dependencies were
removed in 0.53.0, no build file declares them, and there is no
image-recognition feature. Do not re-add them without a new
owner decision.

## Vendored Tasker project (tasker-mcp)

The Tasker config proxy (0.99.0 reads, 0.100.0 gated writes) ships a vendored, modified
copy of the phone project from
[pmaxhogan/tasker-mcp](https://github.com/pmaxhogan/tasker-mcp),
pinned at commit `e45e576e2392841e6f1e2101c201fb9208aa6774`,
under the MIT License, Copyright (c) 2026 Max Hogan. The
vendored files live in `third_party/tasker-mcp/` (LICENSE,
NOTICE, `TaskerMCP.prj.xml`, `js/*.js`); the same XML ships in
the APK at `assets/tasker/TaskerMCP.prj.xml`, with the MIT text
at `assets/licenses/tasker-mcp-MIT.txt`. Modifications: the
`%TaskerMCP_AllowRemote` bypass and the emulator
shared-storage token write are removed, mutating HTTP routes
answer 405 except `/import` and `/config` in asset v2
(project version `1-frecency-rw1`; v1 was read-only,
`1-frecency-ro1`), and MIT headers are added to the JavaScript
sources. HTTP Request event and Set Clipboard arg layouts
derive from dceluis/tasker-mcp (MIT, Copyright (c) 2025 Luis
Sanchez). No upstream server code, action-spec data, fixtures
or docs corpus is vendored, so no other upstream notices
apply. The vendored files remain MIT-licensed and are not
relicensed under Frecency's GPL-3.0. See
`third_party/tasker-mcp/NOTICE` for the full record and the
update procedure (re-audit the `tasker/` diff before bumping
the pin).

## Embedded tsnet node (tailscale.com)

The optional embedded Tailscale node (`tsnet/`, built into
`app/libs/tsnetmobile.aar` by `scripts/build-tsnet-aar.sh` for
`android/arm64`, API 26) links `tailscale.com v1.106.7` (pinned
in `tsnet/go.mod`), Copyright (c) 2020 Tailscale Inc &
contributors, under the BSD 3-Clause License. The full license
text ships in the module (`LICENSE` in the `tailscale.com`
module) and applies to the Go code compiled into the AAR; it
does not relicense Frecency's own code. Transitive Go module
dependencies are pinned by `tsnet/go.mod`/`tsnet/go.sum` and
carry their own upstream notices in their modules.
