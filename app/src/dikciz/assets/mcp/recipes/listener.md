# Change listener endpoints

Read `controlStatus` and `frecency_control_ports_get` before changing the endpoint. Plan the next reachable address and ports first. If direct access is needed, configure and enable bearer authentication through the owner's native settings before exposing a network interface. Prefer the embedded tsnet node for private-network access: it serves both planes over tailnet TLS while the listeners stay on loopback.

The listen address is phone-only: the owner sets it in Settings > Automation > Configure control ports. The record lives in private app storage (`filesDir/control/ports.json`); there is no shared-storage file to edit, and a legacy public copy is migrated into private storage and deleted. Remote `frecency_control_ports_set` changes the WebSocket and MCP ports only and preserves the phone-set listen address; it cannot widen the bind.

Use distinct valid ports. A phone-set `0.0.0.0` listens on all IPv4 interfaces; it is not a client destination. Use the phone's reachable hostname or IP in clients. A specific interface address must exist when binding. Resetting to defaults on the phone restores loopback and can cut off network access.

Saving a changed endpoint restarts both listeners, including while another app is in front. Existing sockets and MCP sessions can close. Reconnect at the new endpoint, initialize and inspect `controlStatus`. Verify the reported binding and actual connection from the intended controlling computer.

For direct binding, network policy must permit computer-to-phone TCP traffic on both selected ports. A tunnel ping or allowed reverse connection is insufficient. Keep phone and computer connected to the intended private network. A lab emulator port forward cannot prove the physical phone's direct network path works.

[Connection guide](frecency://docs/guides/connect).
