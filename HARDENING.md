# Hardened fork notes (deepyeet/dikciz-launcher)

Divergences from upstream psyb0t/dikciz-launcher, for a launcher managed by an
external agent over loopback/Tailscale with fast search, frequent apps and
compartments as the primary surface.

## Auth and listeners
- Remote auth fails closed: no password configured, or auth disabled, means
  no remote owner access. Headerless requests are never owner.
- `remote-auth.json` and `ports.json` live in private app storage
  (`filesDir/control/`), migrated once from shared `/sdcard/Dikciz/control/`.
- Non-loopback binds are refused (forced to 127.0.0.1) until owner
  authentication is configured and enabled.

## Permissions and components
- Flavor manifest: 92 -> 18 permissions. Kept: all-files storage, internet,
  network/wifi state, audio settings, foreground service (dataSync/specialUse),
  notifications, exact alarm, overlay, usage stats, battery-optimization
  exemption, query-all-packages, vibrate, wake lock, legacy storage.
- Removed: SMS, contacts, calendar, call log, phone, location (incl.
  background), camera, microphone, bluetooth, NFC, health connect, media,
  body sensors, activity recognition, write-settings, install-packages.
  Dependent features report `permission_required` or, for device-access
  requirements, `unavailable`/`not_declared_in_build`.
- Accessibility, notification-listener, device-admin and SMS-receiver
  components are not declared.
- `allowBackup=false`. Cleartext traffic only to localhost/127.0.0.1 via
  network security config; AI providers must use HTTPS.

## Script/widget bridge
- New policy action grants: `commandShell`, `commandInstall`,
  `commandTokens`, `commandConfig`. Automation scripts reaching shell,
  apkInstall, remoteTokens/auth or configReplace/seed/reset through
  `context.request` are denied without the matching grant.
- HTML widgets and custom apps have no grant mechanism; those command types
  are denied outright on their bridges.
- Launcher structure is in the same sensitive class: `pageManage`,
  `widgetManage`, `themeApply`, `providerManage` and `restart` require the
  `commandLauncher` policy grant from scripts and are denied outright on
  the HTML-widget and custom-app bridges. Placed content cannot delete
  pages/widgets, apply themes, bind provider widgets or restart the
  launcher (including into safe mode) with owner authority. The older
  placement commands (`addWidget`, `gridSet`, `widgetMove`, `widgetResize`,
  `selectPage`) keep their existing bridge behaviour.
- Token grant bundles `launcher.read` / `launcher.edit` cover launcher
  discovery and structure edits only. They deliberately exclude
  configReplace/configSeed/reset, tap/UI injection, shell, app
  actions/uninstall and restart. Entering safe mode needs the explicit
  `launcher.safeMode` grant; leaving it (plain restart) needs explicit
  `command.restart`. Neither is implied by `launcher.edit`.
- Safe-mode recovery: `configReplace`/`configSeed` in safe mode are
  save-only. The document is strictly validated (`configValidate` is the
  dry-run form) and atomically written, but nothing from it is rendered,
  synced or executed while safe mode is active; it takes effect on the
  next normal restart. Page/widget/theme/provider management stays
  blocked in safe mode.
- Device-access reporting is honest about the stripped manifest:
  requirements whose permission or component is not declared in this
  build report `unavailable` with reason `not_declared_in_build` instead
  of `needsSetup`, and no setup prompt is offered for them. Only
  `needsSetup` requirements can be requested.
- Phone-only by design, no MCP/remote command: setting, replacing or
  clearing the owner password, and writing control-port configuration
  (listen address/ports). Remote clients can read auth/port status and
  enable/disable authentication with an owner credential, but the
  password itself and the listener endpoints change only on the phone
  (Settings > Automation). Do not add remote write paths for either.
- Shell `root` defaults to false everywhere.
- HTML widgets: restrictive CSP (`connect-src 'none'`, no remote
  subresources) plus `shouldInterceptRequest` blocking non-local http(s).
  Widgets that fetched remote data (e.g. weather) no longer work.

## Bundled defaults
- Starter home: one page, quick-apps search + most-used-apps.
- Bundled widget packages reduced to search/frequent oriented set; no
  bundled custom apps; goblin scripts/policies removed from seed.

## Supply chain
- `mavenLocal()` removed; jitpack restricted to `com.github.*` groups.
- Deferred: ML Kit closed AARs, LuaJ/Rhino/dexmaker runtime codegen,
  Health Connect client, and full Gradle dependency verification metadata
  remain. Existing pinned checksums for five SDK artifacts still enforced.

## Safe first run
1. Install APK, open Dikciz, grant all-files access.
2. Set a long owner password before changing any listen address.
3. Grant usage access only if most-used apps should rank by real use.
4. Keep 127.0.0.1; use adb/SSH forwarding or bind the Tailscale IP only
   after the password is set. Never 0.0.0.0.
5. Give agents a scoped token with minimum grants, not the owner password.
6. Choose Dikciz as default Home only when ready; previous launcher remains
   the fallback.
