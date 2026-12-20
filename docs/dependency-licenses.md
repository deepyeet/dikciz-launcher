---
title: "Image recognition dependencies"
description: "Review image recognition SDK and model licenses, Google terms, metrics disclosure and the dependencies bundled with Frecency."
permalink: /dependency-licenses/
nav_order: 1
parent: "Source development"
---

# Image recognition dependencies

Frecency source retains its project license. The image-recognition feature additionally bundles Google's ML Kit text-recognition:16.0.1 and barcode-scanning:17.3.0 SDKs, models and their transitive Android dependencies. These are subject to [ML Kit terms and privacy](https://developers.google.com/ml-kit/terms) and incorporated Google API terms. Do not describe the bundled models as GPL source.

Recognition processes image input and results on the device. Google states that the SDK can contact its servers for maintenance information and sends performance/utilization metrics. This is separate from image uploads. Frecency does not upload images through imageRecognize or documentScan. [Google's installation documentation](https://developers.google.com/ml-kit/tips/installation-paths) describes bundled model behavior.

Pinned direct AAR checksums are verified by the Frecency Gradle dependency check. Build integration is kept in the flavor dependencies and matching upstream overlay. The optional fixture regeneration command fetches a SHA-pinned MIT-licensed Nayuki QR generator; its source header is retained in the verified cache. Committed PNG fixtures need no generator download during ordinary live tests.

The flavor's ProGuard rules preserve ML Kit registrar constructors referenced through manifest metadata. Run recognition against the minified APK when checking a release; compilation does not exercise registrar loading.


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
