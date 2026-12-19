# Custom-event pipeline

Goal: `example.changed` drives a rendered HTML widget, which displays and acknowledges the result. There is no background script runtime (removed in 0.97.0); the publisher is a remote client or another widget.

Read [HTML source](frecency://docs/recipes/event-widget). Install one HTML widget following [widget installation](frecency://docs/recipes/install-widget); preserve existing configuration. Use its real ID and address.

Set the widget record's subscription field:

```json
[{"event":"example.changed","minimumIntervalMilliseconds":0}]
```

Select the widget's page. Read `widgetGet` until its state has `ready: true` and `renderedText: "Waiting"`; this confirms the rendered bridge is listening. Dispatch through `frecency_automation_dispatch`:

```json
{"sourceWidgetAddress":"1H1V-example-widget","actions":[{"type":"emitEvent","event":"example.changed","payload":{"running":true}}]}
```

Replace the example address with the widget's actual full address. Wait for the widget's saved `state.running: true` and visible `Running`. Send `{"running":false}`, then verify the state becomes false and the widget shows `Stopped`.

Publication is asynchronous. An `executed` action alone does not prove the receiver ran. A hidden HTML widget does not receive events; background work belongs in an external app or a remote client reading the event journal. Avoid resetting configuration to install this example.
