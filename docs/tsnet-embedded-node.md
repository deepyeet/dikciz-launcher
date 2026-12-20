---
title: Embedded tailnet node
permalink: /tsnet-embedded-node/
---

# Embedded tailnet node (tsnet)

Status: **spike, default off.** Frecency can join the tailnet as its own
node instead of being reached through the phone's Tailscale app plus an
ingress reverse proxy. Ingress remains the fallback until the embedded
node is proven on device; nothing here changes the current listeners.

## Shape

```
Muse connector ──HTTPS──▶ frecency.<tailnet>.ts.net:443/mcp
                              │  tsnet (Go, in-process, userspace netstack)
                              │  ListenTLS, Let's Encrypt cert for the
                              │  MagicDNS name, auto-renewed
                              ▼
                         127.0.0.1:19002  (existing Kotlin MCP listener)
                         127.0.0.1:19001  (existing Kotlin WS listener, :8443 wss)
```

- Go package `tsnet/tsnetmobile` (gomobile AAR, arm64) owns the node and
  splices decrypted tailnet connections to loopback. Bearer-token auth
  stays in Kotlin, unchanged. Plaintext exists only on `127.0.0.1`.
- No `VpnService`, no TUN, no VPN slot: tsnet is a userspace netstack.
  The official Tailscale app coexists as a separate node with its own
  identity, IP and hostname. Recommended: exclude Frecency from the
  Tailscale app's per-app VPN routing so tsnet's UDP uses the physical
  network instead of hairpinning through the phone's own tunnel.
- Android denies app UIDs `NETLINK_ROUTE`, which breaks vanilla tsnet
  (`netlinkrib: permission denied`, tailscale/tailscale#17311). The fix
  is the blank import of `tailscale.com/feature/androidbin` (merged
  2026-11-22, PR #22581), which registers a synthetic-interface
  fallback. That is why `tailscale.com` is pinned at v1.106.7 or later.
- The AAR is a build artifact (`scripts/build-tsnet-aar.sh`), never
  committed. Builds without it behave identically and report
  `not_compiled_in`; `DikcizTsnetNode` bridges by reflection so there is
  no compile-time dependency. CI/release images do not build the AAR
  yet — a release APK from CI will not contain the node until the
  pipeline grows Go+NDK. Local/WSL release builds run the script first.

## Measured size (2026-12-17, WSL, Go 1.27.5, NDK 28.2.13676358)

| Artifact | Size |
| --- | --- |
| `tsnetmobile.aar` (arm64, `-ldflags="-s -w"`) | 8.0 MB |
| `libgojni.so` inside it | 22,253,776 B |
| Release APK baseline 0.46.3 (universal, stored native libs) | 71,423,930 B |
| Same + AAR | 93,685,761 B (**+22.26 MB, +31%**) |
| Same + AAR + `jniLibs.useLegacyPackaging=true` | 43,781,625 B |

Native libs are stored uncompressed in the current APK, so the delta is
the full `.so`. Legacy packaging deflates every native lib (tsnet
contributes 7.90 MB compressed; ML Kit compresses too), making the APK
27.6 MB *smaller* than today's despite adding tsnet — at the cost of
extracting native libs at install/update and losing mmap-from-APK.
That is a separate decision from this spike; it is not enabled here.
`ts_omit_*` feature tags (ssh, taildrop, webclient, …) only saved
~1 MB of `.so` and risk silently disabling runtime paths, so the spike
builds the full feature set. Trimming is a post-proof optimization.

The AAR is arm64-only. In the universal APK other ABIs carry the dead
weight and the feature refuses to start (`unsupported_abi`); an
arm64-only or split release is the eventual answer if size matters.

## Enrollment (phone-only)

1. Admin console: enable MagicDNS and HTTPS Certificates (DNS page).
   The hostname will appear in public Certificate Transparency logs;
   `frecency.<tailnet>.ts.net` reveals nothing beyond that.
2. Policy file: define the tag and the only grant (below).
3. Admin console → Keys: generate a **one-off, tagged (`tag:frecency`),
   non-ephemeral, pre-approved** auth key with a short expiry (1 day is
   plenty). Tagged nodes have key expiry disabled by default, so the
   node does not need re-authentication every 180 days. Never reusable:
   a reusable key is a standing invitation to join the tailnet.
4. On the phone: Settings → Automation → Embedded tailnet node, enter
   hostname/tags/auth key, Enable. The dialog is a policy dialog (same
   gating as Bridges): accessibility actions and coordinate gestures
   inside it are refused for every actor, Enable/Disable require a
   real owner touch, and non-owners get its nodes/pixels redacted.
   The key field is a password field cleared on dismiss, and the key
   is passed straight to Go — never persisted, never logged, never
   accepted over MCP/WebSocket/config files. (Upstream's control
   client retains its copy in process memory for re-login, another
   reason the key must be one-off.) Config lives in private storage
   (`filesDir/control/tsnet.json`), not `/sdcard/Frecency`, so no remote
   file tool can enable it.
5. Every start — enrollment and each auto-start — requires remote bearer auth enabled and valid (same
   interlock as a non-loopback bind, re-checked, not only at
   enrollment). Both listeners also reject every request when auth is
   disabled or missing, so a node left running across an auth change
   exposes only TLS plus 401s until the next restart refuses to
   start it.

Node state (node key, cert) lives in `filesDir/tsnet` (0700, state
file 0600). `allowBackup` is false, so it cannot be restored onto
another device and clone the identity. Auto-start requires the
enrollment marker written after the first fully successful start, so
a failed first enrollment (bad key, HTTPS certs not yet enabled)
does not make every restart retry an interactive login — fix the
cause and press Enable again in the dialog. Disable keeps state
(re-enable needs no key); to revoke, delete the node in the admin
console and clear app data / delete the state directory. First TLS handshake may pay Let's Encrypt DNS-01
latency; the node pre-warms the certificate at startup.

Certificates are Let's Encrypt, 90-day, auto-renewed by tsnet's
`GetCertificate` while the node runs. The name is publicly trusted, so
the Muse connector's credential injection works exactly as it does for
ingress: re-register the connector with host
`frecency.<tailnet>.ts.net` (same bearer token in the vault), endpoint
`https://frecency.<tailnet>.ts.net/mcp` — note the `/dikciz` prefix
ingress strips goes away.

## ACL identity

The node is `tag:frecency` and should be able to initiate **nothing**.
Only the Muse VM's node may reach it, only on the two TLS ports:

```jsonc
{
  "tagOwners": { "tag:frecency": [] },
  "grants": [
    { "src": ["<muse-vm-node>"], "dst": ["tag:frecency"], "ip": ["tcp:443", "tcp:8443"] }
    // no grant with src tag:frecency: inbound only
  ]
}
```

Advertised tags must match the auth key's tags exactly (or be owned by
them via `tagOwners`), or enrollment is rejected by the control plane.

## Lifecycle, FGS, battery

- The node starts/stops with the control listeners
  (`startControlPlanesLocked` / restart / handoff) and rides the
  existing `specialUse` foreground service that already keeps the
  listeners' process at foreground importance. No new FGS, no new
  permission, no wakelock. If keepalive is opted out, the node dies
  with the process exactly like the listeners do.
- Idle cost is a second magicsock: DERP persistent connection,
  control-plane long poll, NAT-traversal probes, keepalives. This is
  the main unknown and must be measured on device before ingress is
  deleted: A/B 8 h idle (screen off, same network) with the node
  on/off, compare `dumpsys batterystats` / Battery Historian wakeups
  and the Frecency UID's network/radio time; also verify reachability
  after Doze (DERP reconnect latency on first connector call) and
  across Wi-Fi↔cellular handover. Go runtime timers/GC are part of
  that measurement; there is no partial-wakelock API from gomobile.
- Connection cap is 32 concurrent proxied connections; excess are
  refused, not queued. MCP sessions and WS events are long-lived by
  design, so the proxy has no idle timeout.

## Migration plan (ingress → embedded)

1. Ship default-off (this change). Build release APKs with the AAR via
   `scripts/build-tsnet-aar.sh`; confirm `not_compiled_in` builds and
   AAR builds both pass unit tests.
2. Enroll on the phone (above), keep ingress and the `0.0.0.0` bind.
   Verify `https://frecency.<tailnet>.ts.net/mcp` from the Muse VM
   with the bearer token, cert validity, and `wss://…:8443`.
3. Re-register the Muse connector host to the new name; run the
   connector's verified read/write set through it for a few days.
   Ingress stays configured as fallback (connector host flip back).
4. Battery/Doze/handover measurement (above). Go/no-go on numbers.
5. On go: bind listeners back to `127.0.0.1` (closes the plain-HTTP
   tailnet/LAN exposure ingress required), delete the ingress route
   and node, remove the phone's Tailscale-app dependency for Frecency
   (the app itself may stay for other uses).
6. Later, separately: CI Go+NDK AAR build, legacy-packaging or
   arm64-split decision, `ts_omit_*` trimming with on-device tests,
   license notices for the Go dependency graph in the APK.

## Supply chain

- `tsnet/go.mod`/`go.sum` pin `tailscale.com v1.106.7` and
  `golang.org/x/mobile` (gomobile/gobind as Go tool directives, so the
  binder cannot drift from the runtime). `go vet` runs in the build
  script; add `govulncheck` when CI builds the AAR.
- Toolchain pins are in `scripts/build-tsnet-aar.sh` (Go 1.27.5,
  JDK 17, SDK 36, NDK 28.2.13676358). The script prints the AAR
  SHA-256; record it with each release that ships the node.
- Tailscale is BSD-3-Clause; the `.so` statically links its dependency
  graph, whose notices must ship in the APK before a public release
  carries the node (see dependency-licenses doc).

## Certificate state and diagnostics (0.50.5)

TLS certificate failures are no longer silent. The Go node
captures its log output into a bounded ring (200 lines, auth URLs
stripped before storage) and pins certificate lines so they
survive ring churn. Status reports `certReady`, `certError`,
`certErrorAt`, `certAttempts`, `prewarmState`, handshake error
count/last error, and the redacted log tail. `healthy` in
diagnostics requires running and `certReady`; a node that is
running without a certificate is not healthy. Cert state resets
on Start and Stop and clears on any cert failure, so a previous
run's success never makes a fresh or stopped node look healthy;
pinned cert log lines are stripped and truncated exactly like
the main ring, and SNI matching is case-insensitive. Certificate
prewarm retries with backoff and honors rate-limit responses
(15-minute delay). The TLS handshake deadline (75 s) exceeds the
certificate-fetch budget, bare-label SNI is expanded by the
embedded node's own GetCertificate, and wrong-SNI rejections do
not pollute `certError`. Upstream Tailscale excludes the
`cert/`/`cert-status/` localapi routes on Android
(tailscale/tailscale#18245), so `CertPair` returned
`404 page not found` despite MagicDNS/HTTPS being enabled; the
embedded node re-registers those handlers itself on Android
(`cert_localapi_android.go`) and sets `SSL_CERT_DIR` to the
platform CA stores for ACME verification. Certificates live under
`filesDir/tsnet/certs` (app-private, writable). If `certError`
shows ACME/control-plane fetch failures while the node otherwise
runs, check phone VPN split-tunnel exclusion for the app: ACME
egress through a VPN tunnel that excludes or reroutes the app is
the leading cause of silent certificate failure. The settings
Diagnostics page surfaces cert state, `lastError`, and logs
in-process; the `authURL` is never shown there or over MCP.

## Startup stages and log ring (0.104.0)

`tsnetStatus` reports honest, observable startup stages:
`startupStage` is one of `state_dir`, `control_plane`, `netmap`
(entered only when the node's log observes the IPN netmap
transition), `cert_tls`, `proxy_bind`, or `running`;
`failedStage` names the stage a failed attempt died in,
`stageElapsedMs` is the time in the current (or final) stage, and
`startAttempts` is a monotonic process-lifetime counter that
Stop/Start never resets. There is deliberately no DERP stage: it is
not observable from outside the blocking node start, so reporting
one would be a guess.

The Go node keeps a pre-redacted log ring (200 lines / 64 KiB,
separate 20-line cert log). Secrets are redacted in Go before
storage — auth URLs, `tskey-` keys, bearer/JWT/cookie/authorization
values and credential key/value pairs, compound keys included — so
no downstream consumer can leak them. Read it with
`tsnetStatus` `includeLogs: true` and `maxLogLines` (1-200, default
50); `logsTruncated` says whether lines were evicted since the last
Start/Stop. The raw login `authURL` remains phone-UI-only and never
appears in `tsnetStatus` or the log ring. When the loopback MCP
backend is unreachable, the node's MCP TLS port answers a
pre-dispatch `503 {"error":"mcp_backend_unreachable"}` instead of
an ambiguous empty reply; the WebSocket port still closes raw.
Stopping the node tears down established proxy connections as well
as the listeners.
