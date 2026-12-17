---
title: "On-device Frecency assistant"
description: "Configure AI providers and models, context and output budgets, streaming conversations, read-only tools, event rules and background notifications."
permalink: /embedded-chat/
nav_order: 4
parent: "Tutorial"
---

# On-device Frecency assistant

The cheese on Home is your chat button. Tap it to talk to the assistant. When the cheese shows an unread count, tapping it opens Conversations with unread chats first. Each has a bold title and a count badge. Opening a chat clears its count. With no unread replies, chat starts at half height. Drag the top handle up to expand chat and down to return to half height. Tap the handle to switch heights. Closing the panel leaves a running turn active. Hidden replies and subscribed events add an unread badge; reply notifications reopen the conversation. Android notification access controls whether those notifications appear.

The native panel renders streamed Markdown, including headings, lists, code fences, tables and strikethrough. Tap a reasoning or tool record to expand it. Scrolling up stops automatic scrolling. **Latest** resumes it. The panel uses the space above the keyboard while you type and returns to its previous height when the keyboard closes. When a turn runs, its progress and **Stop** appear above the composer.

Tap **Chats** in the header to browse saved conversations. Search their titles or tap a row to resume it. The list shows the current chat, running work and unread replies. A reply stays unread until you open that transcript. **New chat** starts a separate conversation. Use a row's menu to rename or delete it. Back returns to the transcript you were reading. The composer saves a separate draft for each conversation across switches and reopening. An accepted send clears only the submitted draft.

Open **Chat options** (the ellipsis) for model controls, quick tasks, routines, event rules and provider profiles. This screen leaves the transcript and its draft in place. Stop a busy conversation before changing its provider or deleting it.

For questions about the current screen or requests to interact with it, the assistant uses `phone_chat_visibility` to hide its panel, reads a fresh screen snapshot, and reopens the same conversation after checking the result. The tool follows the conversation's chat-control permissions.

## Background activity and Stop

Open the notification shade in any app and tap **Open chat** on **Frecency chat**. This quiet ongoing shortcut opens the normal half-screen conversation over that app, including while the assistant is idle. It does not keep an extra service running and does not require overlay access for a user-initiated tap. Opening it does not send a message. With no configured conversation, it opens the first-run chat instead.

Open **Chat options** and tap **Explain this screen** to dismiss chat and read the app underneath. Notification permission and the **Chat shortcut** channel must be enabled. Android channel settings can hide the shortcut. Reopening Home refreshes it after permission changes or dismissal. Android force-stop and device restart still follow normal app and notification lifecycle rules.

While a turn runs, the **Frecency is working** notification shows its current phase: thinking, writing a reply, finding tools, reading the screen or running a phone tool. It updates quietly in place and contains no prompt, tool arguments, screen contents or reply text. Tap it to reopen that exact conversation, including when another conversation was previously selected.

The notification's **Stop** action uses the same cancellation path as the chat panel and shared command API. It shows **Stopping** and cancels active and queued work in that conversation. Already completed phone actions remain completed, and a synchronous Android operation may finish before cancellation takes effect. A notification from an earlier turn cannot cancel a newer turn. Stop does not delete history, disable event subscriptions or undo phone changes.

After work ends, the active notification disappears when no event rules remain, or returns to waiting for configured events. Hidden replies still have their separate notification. Android's notification permission and channel settings must allow notifications to see these controls; denying them does not prevent opening chat and stopping work there.

## Quick tasks

**Make me a widget** opens a description field. Describe the result, then tap **Create**. The form keeps your description if the queue rejects the request and closes once it is accepted. Frecency saves the current page identity with the queued request and asks the selected model to build a complete HTML/CSS/JavaScript document with independent widget state through the existing phone tools. It preserves existing content and reports missing, locked or full pages. Widget creation requires writable conversation access. Inspect the generated widget and tool results. The model can fail or leave a partial result.

**Explain this screen** uses an optional question from the composer. It hides chat, waits for dismissal, reads the accessibility tree and, when **Supports vision** is enabled in **Chat options > Tune**, captures the visible Android display before contacting the provider. Vision defaults to off. Text-only models receive the accessibility tree and omit image attachments from earlier turns and tool results. With vision enabled, the screenshot becomes an image attachment in the private chat transcript. This turn exposes and executes only read-only tools even if the conversation normally permits writes. It does not change that conversation's saved access setting. Chat requests reopening when the turn finishes; Android background-activity restrictions still apply. A new screen task is rejected while other assistant work is active, so it cannot silently capture a much later screen. If vision is enabled and Android denies the screenshot, the task reports the capture error before contacting the provider. Secure windows, lock screens and Android capture limits still apply.

These shortcuts use the configured model and can incur API usage. Captured screen data goes to that provider and remains in the private conversation history. Opening chat from Home explains Home; to inspect another app, open that app and request the task through the remote API or show chat over it through the shared visibility command.

All ordinary entrypoints accept the same task request:

```json
{"action":"task","task":"widget","conversationId":"CONVERSATION_ID","requestKey":"UNIQUE_REQUEST_KEY","text":"Create a small editable note widget."}
```

Use `task: "explainScreen"` with an optional `text` question for screen explanation. HTTP adds `type: "chatControl"`; MCP uses `dikciz_chat`. The response reports queue identity, not completion. Poll `read`. Reusing a key with the same task and text returns the existing turn without recapture or generation; changed content returns `chat_request_conflict`. Capture and tool failures remain in the transcript. Cancelling a screen task does not request reopening.

## Connect a provider

Follow the [illustrated provider and model setup](screens.md#providers-models-and-access). The [conversation walkthrough](screens.md#assistant-and-conversations) covers header menus, event rules, routines, the keyboard and notification Stop action.

Tap **Add provider** on the first chat screen, or open **Chat options**, **Provider profiles**, then **Add provider**. Choose **OpenAI**, **Anthropic** or **Custom** from **Provider template**. OpenAI and Anthropic fill their standard API base URL and protocol. Custom lets you enter your own HTTP or HTTPS base URL and choose the compatible protocol. Enter the API key and save the connection. Switching templates clears any key typed into the form; existing saved keys still follow the host/protocol retention rules below. Create or select a conversation using that connection, then open **Chat model** in **Chat options** to fetch and choose from its API catalogue. **Refresh chat models** fetches the current list again. Each conversation can choose a different model from the same provider without copying its connection or key. If discovery is unavailable or a private model is not listed, enter its exact ID under **Tune** (model settings). A conversation without a model can hold drafts but cannot send messages or enable event rules.

To change an existing conversation's provider, open **Chat options**, then **Change provider**. Review the destination before you switch. Later requests can send eligible history, attachments and tool results to that provider. Choose **New conversation** on the review screen to start with an empty history at the new provider.

Model limits come first from provider discovery, then from the bundled exact-ID catalog. OpenAI's Models API does not report token limits, so its documented models use that catalog. Anthropic and compatible hosts can supply context and output metadata directly. Unknown IDs show unavailable limits and keep manual budgets. Discovery follows all bounded model pages. Refreshing discovery or opening a conversation preserves saved budgets. Cached provider limits survive launcher restarts and are invalidated when the connection is edited.

The native model settings show the known context/output ceilings. Selecting a model or typing a known ID fills its context size. Automatic output reserves one quarter of context, up to 32,768 tokens, for GLM models and models with a known output ceiling. Other models start at 4,096. Known output ceilings and room for input, summary and safety margin bound the reserve. An inherited thinking budget that no longer fits is disabled. Providing explicit context/output values in `create` or `configure` keeps those values. Re-selecting a known model without token fields restores its context default. A separate documented input ceiling also bounds outbound chat and summary requests.

| Setting | Behavior |
| --- | --- |
| Protocol | `openai` uses streaming Chat Completions; `anthropic` uses streaming Messages. These are wire protocols, including compatible hosts. |
| API base URL | Owner-selected HTTP or HTTPS host, optionally ending in `/v1`. Use HTTPS for public providers. HTTP supports private local/VPN endpoints. Credentials in the URL, query strings and fragments are rejected; redirects are disabled. |
| API key | Stored separately from public profile data, encrypted with Android Keystore AES-GCM. Reads omit it. Blank in an existing profile's UI retains the key. An explicit empty `apiKey` in the API clears it. Changing host or protocol without explicitly supplying a replacement clears the old key. |
| Read-only phone access | Boolean `readOnly`, default `false`. Filters tool discovery and enforces access in the executor for this conversation. |
| Supports vision | Boolean `supportsVision`, default `false`. Enable it for a model that accepts image input. Screen explanations always request accessibility text and add the display screenshot when enabled. |
| Model ID | Per-conversation model selected in the API-backed dropdown or entered manually. Selecting a known model fills its context window and fits the reply reserve to its output ceiling and available input space. Explicit context/output values in the same request win. Models without known limits keep the configured context. |
| Total context tokens | Combined input and output allowance, filled from known model limits when selecting a model. Unknown models start at `131072`; manual values remain editable. |
| Maximum output | Actual provider output cap and reserved reply allowance, editable in Tune. Reasoning and tool calls share the output budget with visible text. |
| Context policy | `drop-oldest` or `summarize`. See below. |
| Summary model | Optional model ID at the same provider. Blank uses the chat model. It must support the configured context size. |
| Summary output | Summary response cap, default `2048`. |
| Reasoning | `auto` leaves provider defaults. OpenAI-compatible hosts receive an explicit `reasoning_effort` for other values; supported values depend on the model. Anthropic accepts `none`, or adaptive thinking with `low`, `medium`, `high`, `xhigh` or `max`, where the model supports that effort. |
| Thinking tokens | Anthropic explicit thinking budget. Use at least `1024`, less than maximum output, with reasoning `auto`. `0` leaves the provider default. |
| OpenAI output field | [`max_completion_tokens`](https://developers.openai.com/api/reference/resources/chat/subresources/completions/methods/create) by default. Choose `max_tokens` for compatible hosts requiring it. Only the selected field is sent. |
| Maximum rounds | Default `32` rounds in which the model can use tools. A turn also caps tool attempts at 128, with at most 16 in one response. At a limit, one final request without tools reports completed work and remaining steps. |
| Turn timeout | Default `300000` milliseconds for the complete turn, including tool work and compaction. |
| Context safety margin | Default `1024` reserved tokens beyond the output allowance. |
| Additional system instructions | Owner instructions appended to the built-in Frecency identity and phone-operation rules. |

When a provider reports an output or context cutoff, the request and response show `incomplete`. Partial text stays visible. Frecency skips every tool call from that response, even if its arguments look complete. Earlier tool results remain in history. For an output cutoff, adjust Maximum output in **Tune**. For a full context window, shorten the input. Send a follow-up to continue with the saved text and results. Reading history does not rerun earlier calls.

**Tune** opens model settings for the current conversation and edits its context size, maximum output/reply reserve, reasoning, thinking budget, compaction, summary model/output, timeout, tool-round limit, safety margin and additional instructions. These values do not change another conversation or create another provider. Changes require an idle conversation; stop active work first. Switching to a different provider retains read-only access and resets the other conversation overrides to that provider's defaults so incompatible model/thinking settings do not carry over.

No provider is contacted until a model-discovery request, owner message or configured event requires it. A model with different reasoning or token constraints can reject a profile; inspect the visible failed turn and correct its settings.

## Conversations and context

Android SQLite stores shared provider connections, independent conversation settings, full messages, reasoning, tool calls/results, queue state and summaries in private app storage. Outbound context selection never deletes the transcript. Uninstalling or clearing app data removes this database and its keys. Home-page resets do not reset chat history.

Existing profiles keep their model and budget defaults. The database upgrade adds conversation overrides without deleting messages, subscriptions, provider IDs or encrypted credentials. Provider edits retain existing defaults; models and tokens are edited per conversation in the native UI. A running turn uses one connection/settings snapshot.

Before every provider request, Frecency subtracts maximum output and the safety margin from total context. It estimates input conservatively using UTF-8 bytes, framing and tool-schema allowances, plus an image allowance. This is not the provider's exact tokenizer or billing count. Set a larger margin when a host has extra framing or image costs.

`drop-oldest` removes complete old exchanges from the outgoing request until it fits. `summarize` sends a completed old prefix to the summary model, saves its summary and checkpoint, then continues with that summary and recent complete exchanges. The summary request reserves its own output allowance. With Claude Sonnet 5.5, **None** uses low-effort between-tools thinking. Other settings use adaptive thinking. The fixed thinking budget does not apply to this model. For Claude models that bind thinking to the request prefix, changes in history, instructions or tools discard the affected reasoning blocks from the next provider request while preserving messages and tool results. Current user input and current tool results stay together. A tool response whose text exceeds half the input budget is represented to the model by a `tool_result_too_large` receipt with its original outcome. The chat transcript retains the full result. The assistant can then make a narrower read or choose a smaller page. If tool results accumulate beyond the available context, Frecency shortens older results in the outgoing request and keeps their call IDs and error flags. The saved results remain in chat. The turn fails explicitly if the request and required tool history still cannot fit. If summarization fails, the current request proceeds with the recent history that fits. The transcript and last successful checkpoint stay saved. Switching provider/model omits incompatible saved reasoning on replay. The transcript retains Anthropic thinking signatures, omitted-text blocks and redacted blocks for replay. Opaque thinking stays encrypted. See the provider's [thinking contract](https://platform.claude.com/docs/en/build-with-claude/thinking).

Failed, cancelled and interrupted requests remain available to later turns under both context policies, together with completed tool results. Replayed tool calls always have a matching result. A call interrupted before its result was saved receives an explicit unknown-outcome result, which is context only and never re-executes the action. Queued future requests stay out of the current turn.

Queue records survive process death. Active generation or tool execution becomes **interrupted**, with no automatic replay of uncertain side effects. Queued work resumes when the launcher/service reconnects. A foreground service keeps active work and configured event listeners visible to Android; force-stop, system restrictions, revoked access or unavailable networking can still interrupt them. Read actual tool results before retrying.

## Phone tools and visibility

Enable **Read-only phone access** in **Model settings**, or configure `settings:{"readOnly":true}` through any entrypoint. It defaults to `false`. Only tools explicitly marked read-only are exposed to that conversation. The turn's trusted access flag also travels through MCP to the shared command executor, which rejects write/control calls with `read_only_violation` before execution. Tool arguments cannot override this flag. Shell execution, jobs that start commands, scripts, settings changes, app launches, messaging, permission prompts and mixed read/write tools are blocked, even when called directly without discovery. Documentation and permitted phone reads remain available. Read-only reads cannot set `autoRequestPermissions:true`; grant missing access manually. Chat history, summaries and logs still persist. This setting restricts the embedded agent, not separately authenticated owner clients. An API settings patch containing only `readOnly:true` can restrict an active turn immediately. Other access changes require stopping active work first.

Each provider request includes a toolCatalogueRevision fingerprint of the installed contracts and trusted launcher access context: `conversationReadOnly` is the saved setting, `turnReadOnly` is the effective restriction, `reason` distinguishes a saved restriction from a screen explanation, and `writeAccessResumesNextTurn` identifies a temporary restriction on an otherwise writable conversation. The executor applies that turn's restriction independently. Screen explanation never rewrites saved access. This current context takes precedence over access claims in older conversation messages. It also identifies the effective allowlist and denylist and whether any write tools are visible. Tune shows conversation tool filters separately from **Read-only phone access**. Switch off **Restrict to listed tools** to clear the conversation allowlist, or leave it on with an empty list to block phone actions. Documentation search remains available. An empty **Blocked phone tools** field clears the conversation denylist. The provider defaults and named-agent restrictions can still apply.

The assistant receives typed tools for Home, installed apps, widgets, scripts, custom apps, files, shell commands and command jobs. Short commands return the actual exit code and output. Chat defaults to Android's app shell when `root` is omitted. Explicit root requests require a working `su`. Use a job ID to read the final outcome of a long command. The agent checks access to both the job tool and the command inside it. Their parameters come from the installed MCP catalogue. The provider sees the current conversation's permitted tools. Calls go through the same executor as external clients, which rechecks access and Android permissions. Chat waits briefly for its tools to reconnect when Android recreates Home. If Home stays unavailable, the turn reports the connection error and keeps completed tool results.

Use `phone_search` for an unfamiliar procedure or a tool outside the core set. Its collection `tools` returns installed schemas. The assistant can execute other discovered tools using `phone_call` and an exact name with a JSON object encoded in `arguments_json`. On rejection, the wrapper returns the installed contract when available. Use `phone_resource` to read an exact URI returned from search. The assistant can reuse contracts until the build or its access changes. Repeated identical discovery requests return a reminder to reuse the earlier result. Identical requests that already failed validation or access checks are skipped until another tool succeeds. Search counts and continuation offsets describe only permitted matches. Two successive rounds of repeated blocked calls or empty tool searches end tool use. Chat gives the model the remaining rounds and calls, then reports the specific limit that stopped tool use. The conversation's configured rounds, total calls and calls per batch are separate limits.

[Skills, agents and rules](assistant-library.md) include bundled guides for widgets, scripts and custom apps. The **Make widget** task loads its guide automatically. In ordinary chat, ask for a guide by name, such as `$dikciz-write-widget`. The assistant can load an enabled skill directly by name with `phone_skill`. Owner rules reload between rounds. Named agents use isolated conversations and inherit access, cancellation and timeout. API keys stay out of model context. The selected provider receives the conversation and any phone data used in it.

Widget authoring targets a page ID and patches the saved widget by its returned address. The bundled skill reads the saved source through that address, even while chat covers Home. The Home summary includes app-group counts, so counting a group's apps needs only one read. For a category of apps, chat starts with the installed app catalogue. It uses the exact component strings to save the titled group with one [placement command](automation-control.md#placement-commands). To verify the widget script ran, show the target page and check state written by the widget. Chat checks the syntax of new or changed enabled Lua scripts before it replaces a configuration. Use [simulation](automation-debugger.md#simulate-a-handler) with a fixture event to check behavior before enabling a script. Custom app edits use the `sourceRevision` returned by the current read. Chat treats an install without `expectedRevision` as create-only. Replacing an edited app requires a fresh read and a matching revision. Provider errors, timeouts and cancellation still have distinct terminal states. Previous tool results stay in the transcript.

Empty streamed tool arguments become `{}` before they are saved. Nonempty arguments must be strict JSON objects; malformed input is rejected without executing an action. Provider replay retains rejected text in a valid JSON object together with the recorded tool outcome. Existing conversations with empty or malformed saved arguments can continue after an update or restart without deleting history or repeating completed operations.

In writable mode, the agent can call `dikciz_chat` to hide its panel, inspect another app through existing launch/UI/screenshot tools, and request chat again. Models with **Supports vision** enabled receive screenshot PNG results as image attachments. Visibility requests report `show_requested` or `hide_requested`; poll status or inspect the UI to confirm the result. Android can block background activity launches without the required access. These requests do not unlock the phone or bypass Android permissions.

## Event-driven conversations

Open **Chat options**, then **Event rules**, or use `subscribe`. Rules replace that conversation's complete rule list. Each has an optional unique ID, a canonical automation `subscription`, and task `instructions`. For example:

```json
{
  "action": "subscribe",
  "conversationId": "CONVERSATION_ID",
  "rules": [{
    "id": "owner-check",
    "subscription": {"event": "example.check", "minimumIntervalMilliseconds": 60000},
    "instructions": "Read this event and report the relevant phone state."
  }]
}
```

Native and custom events use the existing event names and filters described in [automation control](automation-control.md). Rules persist across panel closure and launcher restart. They can cause paid provider requests while the panel is hidden. The default interval is 60 seconds, minimum one second; each conversation admits at most one queued event turn while work is active. Frecency excludes its own notification events to avoid reply loops. Clear rules with `rules: []` to disable automation. In writable mode, the model can configure rules through `dikciz_chat` when the owner's task calls for it.

## Shared command API

Use WebSocket `chatControl`, HTTP `/v1/automation` with `type: "chatControl"`, MCP `dikciz_chat`, or the existing Lua/HTML native-command bindings. They share the command implementation and response/error contract. Discover schemas from the installed build before use.

| Action | Fields and result |
| --- | --- |
| `status` | Busy/visible/full-screen state, active conversation and total unread count. |
| `profiles` / `profileSave` | List public profiles, or save validated `profile`. Credentials are write-only. |
| `models` | Discover models for `profileId`. |
| `create` | Create with `profileId`, optional `title` and `settings` overrides. |
| `list` | Conversation pages with `limit` and `offset`. |
| `read` | `conversationId`, optional message `limit`/`offset`; returns conversation metadata, display messages and effective `settings`. |
| `rename` | Set `title` for `conversationId`. |
| `settings` | Read effective `settings`, saved `overrides`, `profileId` and protocol for `conversationId`; no credentials. |
| `configure` | Patch `settings` and/or change `profileId` for an idle `conversationId`. A patch containing only `readOnly:true` may restrict an active conversation. Settings accept model and execution fields only. A provider change retains read-only access and clears other prior overrides before applying the patch. Set `toolAllowlist` or `toolDenylist` to JSON null to clear that conversation override. |
| `delete` | Delete an idle conversation and its messages/rules. |
| `send` | `conversationId`, `text`, unique `requestKey`. Returns queue identity and state. Reusing the key with the same text returns the existing turn; different text fails with `chat_request_conflict`. |
| `task` | `conversationId`, `requestKey`, and `task` (`widget` or `explainScreen`). Widget creation requires `text`; screen explanation accepts an optional question. See Quick tasks. |
| `stop` | Cancel active and queued work for `conversationId`. Completed effects remain completed. |
| `subscribe` | Replace `rules` for `conversationId`. |
| `show` / `fullscreen` / `hide` | Control the panel independently of running work. `show` accepts optional `conversationId` and `fullScreen`. |

A connection-only profile needs `name`, `protocol`, `baseUrl` and optional `apiKey`. Legacy model/budget defaults remain accepted for existing clients. After `models` discovery, configure the selected conversation through any binding:

```json
{"action":"configure","conversationId":"CONVERSATION_ID","settings":{"model":"MODEL_ID","contextTokens":131072,"maxOutputTokens":8192,"reasoning":"medium"}}
```

A new provider with no explicit output budget uses automatic sizing. Supplying `maxOutputTokens` at profile creation sets a fixed provider budget. Older profiles stored 4096 even when the owner omitted the field. Frecency treats that legacy provider value as automatic. A saved conversation override of 4096 stays fixed.

Partial settings patches preserve the other overrides. Credentials, host and protocol are rejected inside `settings`; use `profileSave` to edit a connection. Invalid budgets leave persisted settings unchanged.

Queue acceptance is not completion. Poll `read` for complete, incomplete, failed, cancelled or interrupted messages and inspect tool outcomes. Common errors include `validation_failed`, `chat_profile_missing`, `chat_conversation_missing`, `chat_provider_error`, `chat_busy` and `chat_request_conflict`.

## Development and tests

[Koog 1.3.0](https://github.com/JetBrains/koog) supplies provider protocol clients and streaming frames; [Markwon 4.6.2](https://github.com/noties/Markwon) renders native Markdown. Both use Apache-2.0. The Ktor adapter uses its OkHttp engine on Android. A small Frecency adapter preserves Anthropic signature/redacted blocks and places OpenAI screenshot images in user content after the tool results. Frecency owns SQLite persistence, context policies, the durable queue, event routing and its MCP adapter. The native UI follows [Chatz](https://github.com/psyb0t/chatz)'s chat behavior.

The private Android Lab suite serves fake OpenAI/Anthropic model discovery and SSE responses through a lab-only reverse mapping to Android loopback, so tests work without emulator Wi-Fi. It exercises the real Android database, shared commands, native panel and MCP tools without a paid API key:

```bash
make dikciz-test DIKCIZ_TEST_SELECTOR=test_chat_agent
```

See the [source architecture](https://github.com/psyb0t/dikciz-launcher/blob/main/app/src/dikciz/README.md) and [test guide](https://github.com/psyb0t/dikciz-launcher/blob/main/tests/README.md) for the pinned build and lab workflow.

## Companion workflows

[Run a read-only assistant routine](assistant-routines.md).


Open **Frecency > Skills, agents & rules** to edit and validate assistant instructions. The bundled guides teach self-authoring through revision-checked tools. Use **Frecency > Automation debugger** for paged event, handler and command traces, retained payloads and effect-free Lua/JavaScript simulation. Read [instruction management](assistant-library.md#manage-instructions-on-the-phone) and [the debugger guide](automation-debugger.md).
