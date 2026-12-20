# Restart and reconnect

1. Read `deviceInfo` and confirm the serving package is the intended release or debug installation.
2. Call `frecency_restart` with no arguments. Preserve its `state: "scheduled"` and `instanceId` before the connection closes.
3. Reconnect to the same host and port, initialize a new MCP session and read `deviceInfo` until `application.instanceId` differs from the acknowledged value.
4. Verify the expected version, configuration and current Home state. A scheduled acknowledgement is not completed recovery.

Restart recreates the activity and listeners without killing the process or clearing saved configuration. It does not switch debug and release or alter Android's Home role. Use the separately discovered `launcherHandoff` operation for an authorized switch between installed builds and verify which package answers afterward.

APK replacement stops the old process. The package-replaced receiver restores automation and requests Home startup; default Home permits automatic reopening when Android allows it (no overlay permission is declared since 0.104.0). Manufacturer restrictions can still require tapping **Frecency updated** or opening Frecency manually. A socket cannot revive a force-stopped package.

Do not use the launcher's own shell to kill its only recovery path. [Discovery](frecency://docs/guides/discovery) explains instance identity. [Connection](frecency://docs/guides/connect) explains session recovery.
