# Logs and diagnosis

Start with `automationStatus` for widget subscription state and Android access, and the automation history for retained event/command traces.

Persistent JSON Lines logs live under `/sdcard/Frecency/logs/` in daily `YYYY-MM-DD.log` files. Configuration controls `logging.level`, `retentionDays` and `maxTotalBytes`. Defaults are `info`, seven days and 16777216 bytes. Use `debug` only when the owner wants more diagnostic detail. Valid configuration changes reload logging settings. Retention also respects the disk budget.

If a widget event appears undelivered, check the widget is rendered, its subscription event, activation state and Android access. A publish acknowledgement does not prove a receiver ran.

Use the file API for selected raw log chunks when the safe viewer lacks the needed detail. Downloaded files are not redacted by that viewer. Avoid exposing personal data or credentials. Read only the authorized diagnostic window.

For process and system messages, [stream logcat](frecency://docs/recipes/stream-logs). Unprivileged Android logcat cannot expose every system or other-app record. Root is optional and must be explicitly authorized. `diagnostics` also reports HTML renderer counts and document budgets.
