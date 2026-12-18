# Security boundaries

These controls operate with the owner's Frecency permissions: clients can change the home, read accessible files, run scripts and request shell commands. Bind only to intended interfaces, use a private network, restrict incoming access and enable bearer authentication before network exposure.

The password API reports status but never returns, replaces or clears the password remotely. `/sdcard/Frecency/control/remote-auth.json` holds the owner bcrypt verifier and token digests, not plaintext. File commands reject this record, its .bak/.new aliases, lock file and canonical aliases; management commands also protect ancestor moves/deletes — across HTTP, WebSocket, MCP, HTML and Lua. An unrestricted app-UID or approved root shell can still reach what its Android identity permits, so the verifier is not ADB-only. Never retrieve or publish authentication records as routine diagnostics.

Permission prompts need owner review and explicit retry; a notification is not a grant. Accessibility, install, notification access and root stay separate; app shell is not ADB shell. [Permissions](frecency://docs/guides/permissions). [Shell](frecency://docs/guides/shell).

## Named token grants

Read `frecency_remote_access_info` first. Discovery hides unauthorized commands; direct attempts fail `remote_permission_denied`. Documentation is not a grant.

Owner credentials or matching explicit grants can use `frecency_remote_tokens` (catalog/list/create/update/revoke/rotate), which can delegate owner access. create returns the secret once; list never returns verifiers or secrets. Full owner access is the separate owner grant. Revocation/updates need no listener restart; reconnect persistent clients after editing their token.

Launcher bundles: `launcher.read` covers home/widget reads, launcher/provider/app catalogues, configValidate; `launcher.edit` adds page/widget/theme/provider management, addWidget, gridSet, move/resize, selectPage. `launcher.read.v2`/`launcher.edit.v2` are the same plus chromeGet (edit.v2 also chromeSet); the originals exclude chrome. None includes configReplace/seed/reset, tap/UI injection, shell, app actions/uninstall, restart. Safe-mode entry needs `launcher.safeMode`; plain restart needs `command.restart`. Mutating launcher management is sensitive: HTML widgets/custom apps denied, scripts need `commandLauncher` (chrome needs `commandLauncherChrome`; keepalive `commandControlKeepalive`). Owner-password set and control-ports write are phone-only.

Every command has an explicit command.<type> grant; enum selectors add narrower scopes. Legacy grants keep their boundaries. Explicit shell/SDK/code/configuration/credential grants can delegate owner-equivalent authority. Jobs retain caller grants and restrict records to the caller. ui.control is broad in other apps but cannot act on Frecency. Without events.read, WebSocket receives only replies; without UI read, hello is an empty restricted snapshot. Android access is checked independently.

## Classification and attenuation (0.39.0)

Commands/actions are classified by selector cell; scripts need policy bucket grants (`commandDataRead.<domain>`, `commandDataWrite.<domain>`, `commandAudit`, etc.), HTML widgets/custom apps keep only allowlisted cells (appInventory/deviceTelemetry included, usage/foreground denied), and wrappers re-check inner commands under the originating actor. Delegation is attenuated: a token mints only authority it holds, `owner` is ungrantable by non-owners, restricted `smsAddresses` need non-empty subset children, and parent disable/narrowing/revocation disables descendants. Owner automation units are activation-pinned, inactive after change until explicit owner activation (`resourceControl` target `activation`, exact unit keys; saving never pins); `automationStatus` lists `inactiveUnits` with diffs.

## Policy core (0.45.0)

Owner-only restrict-only rules (`frecency_policy_*`) only deny, never widen; `command.policy*`/`commandPolicy` inert. Protected recovery stays owner-available.
