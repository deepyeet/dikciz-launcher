---
title: "Dependency licences and notices"
description: "Licences and notices for the third-party code and assets bundled with Frecency, checked against the resolved build."
permalink: /dependency-licenses/
nav_order: 1
parent: "Source development"
---

# Dependency licences and notices

Frecency is free software under the GNU General Public License,
version 3; see `LICENSE` and `NOTICE` in the repository root.
This page inventories the third-party code and assets that ship
in the APK, checked against the resolved
`dikcizReleaseRuntimeClasspath` dependency graph and the POM
licence metadata of the resolved artifacts. Reproduce the
inventory with:

```sh
./gradlew :app:dependencies --configuration dikcizReleaseRuntimeClasspath
```

No Google ML Kit SDK, model or Google Play services library is
bundled. An earlier version of this page claimed otherwise; the
image-recognition code that used ML Kit was removed in 0.53.0
and no build file references it.

## Upstream base

| Component | Version | Licence |
|---|---|---|
| Fossify Launcher (base in `app/src/main`) | forked | GPL-3.0 |
| Dikciz launcher fork (descended from) | forked | GPL-3.0 |
| Fossify Commons (`org.fossify:commons`) | 6.1.6 | GPL-3.0 |

## Direct runtime dependencies

Declared in `app/build.gradle.kts` and `gradle/libs.versions.toml`
for the `dikciz` flavour:

| Component | Version | Licence |
|---|---|---|
| AndroidX Room (`androidx.room:room-runtime`, `room-ktx`) | 2.8.4 | Apache-2.0 |
| AndroidX RecyclerView (`androidx.recyclerview:recyclerview`) | 1.2.1 | Apache-2.0 |
| Kotlinx Coroutines (`org.jetbrains.kotlinx:kotlinx-coroutines-android`) | 1.10.2 | Apache-2.0 |
| Favre BCrypt (`at.favre.lib:bcrypt`, with `at.favre.lib:bytes` 1.5.0) | 0.10.2 | Apache-2.0 |
| Shizuku API and provider (`dev.rikka.shizuku:api`, `provider`, `aidl`, `shared`) | 13.1.5 | MIT |

The Shizuku and RecyclerView artifacts are additionally pinned
by SHA-256 in `app/build.gradle.kts` and verified at build time.

## Transitive runtime dependencies

Everything else in the APK arrives transitively, mostly through
Fossify Commons. By licence family, from the resolved graph:

- **Apache-2.0** — AndroidX (activity, appcompat, compose,
  core, fragment, lifecycle, savedstate, sqlite and the rest),
  Material Components 1.13.0, Accompanist 0.25.1, Kotlin
  standard library 2.3.10, Kotlinx serialization, Gson 2.13.2,
  Jackson Core 2.21.0, FreeMarker 2.3.34, Joda-Time 2.14.0,
  RxJava 1.3.8 and 2.2.10 with RxAndroid, PatternLockView,
  Reprint, RecyclerView-FastScroller and RTL ViewPager 2.0.2
  (the last four are JitPack artifacts pinned by commit; their
  upstream repositories carry the Apache-2.0 text).
- **Apache-2.0 and Simplified BSD** — Glide 5.0.5 and its
  Compose, KTX and RecyclerView integration modules, under
  Glide's dual licence as declared in its POMs.
- **MIT** — jsoup 1.22.1 and Vinnie 2.0.2, besides Shizuku
  above.
- **FreeBSD (BSD-2-Clause style)** — ez-vcard 0.12.2, as
  declared in its POM.
- **CC0** — Reactive Streams 1.0.2.

No other licence family appears in the resolved runtime graph.
Test-only libraries (JUnit, Robolectric, Roborazzi, AndroidX
Test), build plugins (Android Gradle Plugin, Kotlin, KSP,
Detekt, Kover) and the documentation site's Node dependencies
(`website/package.json`) are not shipped in the APK.

## Bundled assets

- **Fonts** — Inter, JetBrains Mono, Space Grotesk and Comic
  Neue, each under the SIL Open Font License 1.1. The licence
  texts ship in the APK at `assets/licenses/*-OFL.txt`.
- **Icons** — Material Symbols Rounded icons
  (`res/drawable/ui_*.xml`), Copyright Google LLC, Apache-2.0;
  text at `assets/licenses/material-symbols-Apache-2.0.txt`.
- **Tasker project** — the vendored, modified tasker-mcp phone
  project in `third_party/tasker-mcp/`, MIT, Copyright (c) 2026
  Max Hogan, pinned at commit
  `e45e576e2392841e6f1e2101c201fb9208aa6774`, with HTTP Request
  and Set Clipboard layouts derived from dceluis/tasker-mcp
  (MIT, Copyright (c) 2025 Luis Sanchez). It ships at
  `assets/tasker/TaskerMCP.prj.xml` with the MIT text at
  `assets/licenses/tasker-mcp-MIT.txt`, and is not relicensed
  under GPL-3.0. See `third_party/tasker-mcp/NOTICE`.
- **Data tables** — the known-apps, popular-apps, classifier,
  graph-prior, search-alias and documentation corpora under
  `app/src/dikciz/assets/` are project data under the project
  licence.

## Optional embedded tsnet node

Builds that include `app/libs/tsnetmobile.aar` additionally
link the Go module in `tsnet/`: `tailscale.com` v1.106.7
(BSD-3-Clause, Copyright (c) 2020 Tailscale Inc and
contributors) and the modules it links for `android/arm64` —
28 third-party modules in total: 15 BSD-3-Clause (including
the `golang.org/x/*` modules), 6 Apache-2.0, 5 MIT and
2 BSD-2-Clause, plus `golang.org/x/mobile` (BSD-3-Clause) for
the gomobile binding. Versions are pinned by `tsnet/go.mod`
and `tsnet/go.sum`; each module's licence text ships in the
module. The tsnet-free build contains none of this code and
no `libgojni.so`; see the reproducible-build check in
`scripts/check-reproducible-build.sh`.
