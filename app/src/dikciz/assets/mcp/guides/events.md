# Custom events

Event names start with a letter, contain 1 through 128 characters, and use letters, digits, `.`, `_`, `:` or `-`. Use a namespace such as `example.start`. Payloads are JSON values accepted by the current action schema; use small objects with stable keys.

Publish through MCP `frecency_automation_dispatch`, HTTP or WebSocket `automationDispatch`, or HTML `dikciz.emitEvent`. A network dispatch needs a valid HTML `sourceWidgetAddress` and an action such as:

```json
{"type":"emitEvent","event":"example.start","payload":{}}
```

An HTML widget receives matching `eventSubscriptions` through `frecency.onEvent` only while rendered; there is no background script runtime (removed in 0.97.0), so background work belongs in an external app or a remote client. Live delivery is transient. The SQLite [event journal](frecency://docs/guides/event-replay) preserves bounded replay across process death, with explicit loss and named consumer acknowledgements. It never retries side effects automatically.

Subscription records specify `event` and `minimumIntervalMilliseconds`. Use the current schema for filters and coalescing fields. Rate limits and coalescing can intentionally skip repeated work. Avoid emitting the same input event from its own handler.

WebSocket subscribers can observe `automation_event` records. MCP's resources are static documentation; they do not subscribe to automation events. After MCP or HTTP dispatch, inspect a widget acknowledgement or the automation history. An `executed` publish outcome confirms publication, not completion of every asynchronous consumer.

Read [pipeline setup](frecency://docs/recipes/event-setup) and its linked widget section for a complete example.
