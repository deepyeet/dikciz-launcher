---
title: Automation debugger
description: Browse persistent event and command traces and inspect retained payloads.
permalink: /automation-debugger/
parent: Operations
nav_order: 1
---

# Automation debugger

An automation was supposed to do something. Did the event even fire? Open **Settings > Diagnostics > Automation debugger**, find the event and follow it to the phone command.

## Browse what happened

1. Start on **Events**, or choose commands or all records from the filter.
2. Use **Older** and **Newer** to browse retained history. Each row shows its kind, outcome and start time.
3. Tap a row to inspect the selected record and its trace. Parent IDs link the cause to its work. Long traces have their own paging controls.
4. For an event, choose **Event payload** to inspect retained data.

<div class="docs-gallery">
<figure><img width="280" src="images/automation-workbench/history.png" alt="Automation debugger filtered to events with an example device inspection event"><figcaption>Browse retained events.</figcaption></figure>
<figure><img width="280" src="images/automation-workbench/trace.png" alt="Event trace linking an example event, its device-check app and a device information command"><figcaption>Follow the event to its handler and commands.</figcaption></figure>
</div>

A completed record means that execution returned. Verify the operation's own delivery or launch result before claiming an external effect completed. An interrupted record has an uncertain final effect. Do not automatically replay writes after interruption.

Simulation ran script source only and was removed with the script runtime in 0.97.0; history and retained-payload inspection remain.

## History and payload retention

SQLite keeps completed trace metadata for seven days, up to 20,000 records, with pruning during recording and reads. Running rows become interrupted after process death. History begins when this feature is installed. It is not a record of every Android action or previously unrecorded work.

Event payloads stay in the separately bounded [event journal](event-replay.md). Its defaults are 60 minutes, 2,048 events and 8 MiB. Metadata can remain after a payload expires. Payload inspection reports expired, omitted and restarted-journal cases explicitly and rechecks current Android source permissions.

Traces link dispatched events, synchronous widget deliveries and shared commands. Asynchronous WebView callbacks create separate command traces; [command activity](operations.md) retains their widget identity. Metadata excludes command arguments, results and event payloads.

## API reference

| Ordinary command | MCP tool | Required input and result |
| --- | --- | --- |
| `automationHistory` | `frecency_automation_history` | Optional exact `kind`, `name`, `outcome`, `traceId` and `recordId` filters. `limit` 1 to 200 and `offset` 0 to 1,000,000. Returns newest-first `items`, `total` and `hasMore`. |
| `automationHistoryEvent` | `frecency_automation_history_event` | Event `recordId`. Returns the retained event after current source-access checks. |

Records contain `id`, `traceId`, `parentId`, `kind`, `name`, `sourceRevision`, `startedAt`, `finishedAt`, `trigger`, `outcome` and `code`. Times are Unix milliseconds. A zero `finishedAt` means completion was not observed.

Remote clients need explicit operation grants. The event-payload grant can disclose every retained event source, subject to Android access.

The [command reference](command-reference.md) contains the installed input schemas.
