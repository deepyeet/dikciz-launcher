# Connect to the phone

The default device ports are WebSocket `19001` and HTTP/MCP `19002`, bound to `127.0.0.1`. Loopback is reachable only on the phone or through forwarding. The embedded tsnet node is the primary private-network path: it serves both planes over tailnet TLS while the listeners stay on loopback. Direct network binding is the fallback: the listen address is phone-only (Settings > Automation > Configure control ports); the record lives in private app storage (`filesDir/control/ports.json`), never in shared storage, and a legacy public copy is migrated into private storage and deleted. Remote `frecency_control_ports_get`/`frecency_control_ports_set` read and change ports only, never the listen address. See [listener changes](frecency://docs/recipes/listener).

Connect to the phone's real Wi-Fi or private VPN hostname, never `0.0.0.0`. Tailscale policy must allow traffic from the controlling computer to the phone's TCP ports. The listeners have no built-in TLS. Use a trusted private network and bearer authentication.

| Interface | Endpoint | Delivery |
| --- | --- | --- |
| MCP | `http://phone.example:19002/mcp` | Streamable HTTP, JSON-RPC tools and resources. |
| HTTP | `http://phone.example:19002/v1/automation` | One JSON command per POST; shell streams use SSE. |
| WebSocket | `ws://phone.example:19001/v1/automation` | Commands and persistent event delivery. |

Send `Authorization: Bearer <password>` when enabled. Native clients omit `Origin`; untrusted browser origins are rejected. The supplied client reads `FRECENCY_REMOTE_BEARER_TOKEN` from the environment (`DIKCIZ_REMOTE_BEARER_TOKEN` is a legacy alias). Keep credentials out of command arguments, logs and shared files.

Modern MCP 2026-07-28 uses stateless server/discover and per-request protocol/capability metadata, MCP-Protocol-Version and matching Mcp-Method/Mcp-Name headers. Legacy clients initialize with 2025-11-25, 2025-06-18 or 2025-03-26, retain Mcp-Session-Id and send notifications/initialized; modern metadata is optional there. The supplied client manages its connection. Resources and tools share authentication and Origin checks.

CLI: `python3 scripts/frecency-control.py mcp-read frecency://docs/index --host phone.example --port 19002 --pretty`.
