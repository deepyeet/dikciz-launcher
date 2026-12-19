# Typed actions: state and events

Actions differ from ordinary commands. HTML uses frecency.dispatch({actions}); MCP uses frecency_automation_dispatch; HTTP/WebSocket use automationDispatch. Network dispatch requires an existing HTML sourceWidgetAddress. Arrays contain 1..8 actions and execute in order without rollback. Inspect each outcome.

Every record has type. Required fields:
- selectPage: pageId.
- patchWidget: widgetAddress and values.
- patchState: values object. Replaces the source widget state in HTML/network dispatch.
- patchDom: widgetAddress, selector (max512 chars) and values.
- emitEvent: event (valid custom name) and payload object; optional coalescingKey.

Saved state replacement is not a merge. Preserve prior keys when needed. JSON null is a saved value, not key deletion.

For HTML, JSON patchWidget values support title, html, css, javascript, state, itemStates and eventSubscriptions, at most6 fields. The parser accepts text for compatible text targets. Layout is not a patch field. eventSubscriptions replaces the full array, at most128 entries, using the saved-configuration validator. widgetGet returns the current list. Use automationDispatch with an actual HTML source address for the JSON contract, or edit the saved widget record.

patchDom values: text, html, value, className and string-valued attributes (max16). DOM changes are transient. Saved source changes can recreate the WebView. Long press opens whole-widget controls; native Delete removes the entire WebView and owned files.

HTML command calls have owner authority subject to Android access and the widget cell allowlist. Keep event handlers' journal reads nonblocking.

[Device actions](frecency://docs/guides/actions-device), [UI actions](frecency://docs/guides/actions-ui), [Events](frecency://docs/guides/events). Full reference: https://github.com/psyb0t/dikciz-launcher/blob/main/docs/typed-actions.md
