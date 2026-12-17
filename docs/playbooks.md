---
title: "Playbooks"
description: "Multi-step verified workflows and per-app state machines: hash-pinned activation, dry-run, closed action allowlist, idempotency, rollback and event derivation."
permalink: /playbooks/
nav_order: 17
parent: "Remote control"
---

# Playbooks and app state machines

T9 (0.49.0, review fixes 0.49.1/0.49.2) adds two executable-definition surfaces:

- **Playbooks**: multi-step workflows over named states. Each
  state has a detection predicate; each transition has one
  allowlisted action and a postcondition that must be observed
  before the next step. The executor detects the current state
  before every step, aborts on an unknown state, and never
  guesses.
- **App state machines**: per-app states advanced by journal
  events. Passive transitions are derived deterministically from
  the event journal; a transition carrying an action is never
  executed unattended — it becomes *pending* until an authorized
  caller advances it through the same verified executor.

Tool count 308 → 325 (17 new commands). No new Android
permissions, components or exported surfaces.

## Storage and activation

Definitions are JSON documents on shared storage:

- `Dikciz/playbooks/<id>.json`
- `Dikciz/app-state-machines/<id>.json`

Shared storage is untrusted: a definition is **inert until
activated**. Activation (Settings > Automation > Playbooks on
the phone, or `playbookActivate`/`appStateMachineActivate` from
the owner UI or owner token) pins the exact definition document
in private storage (`filesDir/control/activation-pins.json`).
The revision is the SHA-256 of the file bytes. Any edit changes
the revision, the pin no longer matches, and the definition is
inactive until re-activated — a changed revision cannot run
risky transitions on a warning alone. Saving never activates.
Save/delete use `expectedRevision` compare-and-swap (`""` is
create-only). Symlinks and paths escaping the definition
directory are refused; the document `id` must match the file
name.

Run records and machine cursors are private state
(`filesDir/control/playbooks.json`), excluded from backup, sync,
undo and public config. Corrupt private state fails closed
(`playbook_state_corrupt`); the owner-only
`playbookActivate` action `resetRunState` clears it. A run left
`running` by a process death is marked `interrupted` with
`outcomeKnown:false` on next load and is never replayed.

Downgrade: older builds ignore both definition directories and
the private state file. Re-upgrading with unchanged files keeps
pins, run history and machine cursors.

## Playbook document

```json
{
  "version": 1,
  "id": "open-mail-inbox",
  "title": "Open mail inbox",
  "package": "com.example.mail",
  "entry": "elsewhere",
  "goal": "inbox",
  "maxSteps": 16,
  "timeoutMilliseconds": 120000,
  "inputs": [
    {"name": "query", "type": "string", "required": false,
     "default": "inbox", "maxLength": 64}
  ],
  "gates": {"requireUnlocked": true, "forbidInHand": true},
  "states": [
    {"id": "elsewhere",
     "detect": {"kind": "launcherPage", "pageId": "home"}},
    {"id": "mail-home",
     "detect": {"kind": "foregroundPackage",
                "packageName": "com.example.mail"}},
    {"id": "inbox",
     "detect": {"kind": "accessibilityNodePresent",
                "text": "Inbox"}}
  ],
  "transitions": [
    {"from": "elsewhere", "to": "mail-home",
     "action": {"type": "appAction",
                "request": {"action": "launch",
                  "component": "com.example.mail/.MainActivity"}}},
    {"from": "mail-home", "to": "inbox",
     "action": {"type": "accessibilityAction",
                "request": {"action": "click",
                  "target": {"text": "{{query}}"}}},
     "rollbackAction": {"type": "accessibilityAction",
                        "request": {"action": "click",
                          "target": {"text": "Back"}}},
     "onFailure": "abort"}
  ]
}
```

Rules enforced at parse/validate time (strict keys everywhere,
bounded sizes: 128 KiB document, 64 states, 128 transitions, 16
inputs, 64 steps, 600 s run timeout):

- Every state is reachable from `entry`; `goal` is required and
  differs from `entry`; state and transition ids are unique.
- A transition may carry a `guard` detection predicate; when
  several transitions leave the current state, the first whose
  guard verifiably holds is chosen (branching). No matching
  guard aborts the run. Machine guards are evaluated live at
  derivation/advance time through the caller's grant-filtered
  detection surfaces (the journal carries no historical
  detection snapshot): a verifiably false guard means the event
  does not take that transition, and an unverifiable guard stops
  derivation at that event (`guardBlockedTransition` in status;
  advance records `guard_blocked` and never moves the cursor
  past it).
- `postcondition` defaults to the target state's `detect`. It
  must discriminate: if it already verifiably holds before the
  action, the step is recorded `already_satisfied` and the
  action is skipped.
- `onFailure` is `abort` (default), `retryOnce` (two attempts),
  or `goto:<state>`.
- `verification:"allowUnverified"` is the only way a step may
  complete without an observed postcondition; the run outcome
  is then `completed_unverified`, never `verified`. An action
  transition with required verification must be verifiable by
  construction — an explicit `postcondition` or a target state
  with `detect` — and is rejected at validate time otherwise,
  instead of refusing as unverifiable on every advance. A
  `postcondition`/`guard` of kind `state` must reference a
  detectable state. Passive (action-less) machine transitions
  may not carry `postcondition` or `allowUnverified`: they are
  derived, not verified.
- Inputs are typed (`string`/`number`/`boolean`), bounded, and
  substituted only inside action request fields as
  `{{name}}`. A whole-string placeholder preserves the type;
  embedded placeholders interpolate scalars. The substituted
  action is revalidated against the allowlist before dispatch,
  so an input cannot widen the verb or type.

## Closed action allowlist

Only these actions exist in a definition, each shaped
`{"type": …, "request": {…}}` with a fixed per-type request
shape so fields cannot be smuggled into the inner command. Everything else —
shell, generic intents, `intentTyped`, configuration writes,
token administration, privileged bridges, layout apply, SDK or
bridge calls, launcher semantic tap/long-press/set-text/scroll —
is rejected at validation:

| Action | Shape | Notes |
| --- | --- | --- |
| `accessibilityAction` | `action`: `click`/`longClick`/`focus`/`clearFocus`/`scrollForward`/`scrollBackward`/`setText`/`select`, `target`: exactly one of `text`/`contentDescription`/`viewIdResourceName`, optional `text` for `setText` | Node resolved from a fresh accessibility snapshot at execution; clipboard verbs excluded. Presence gate applies. |
| `appAction` | `action`: `launch`/`appInfo`, `component` | No uninstall/force-stop/clear-data. |
| `selectPage` | `pageId` | Previous page captured as implicit rollback. |
| `notificationManage` | `action`: `dismiss`/`snooze`, `packageName`, `durationMilliseconds` required for snooze | Newest active notification for the package, resolved to its exact key at execution; per-app notification policy enforced by the inner handler. Reply is messaging and token-bound, so it is excluded. |
| `wait` | `milliseconds` (≤ 60 s) | No authority; bounded sleep. |

Detection kinds: `always`, `foregroundPackage`, `launcherPage`,
`semanticNodePresent/Absent`, `accessibilityNodePresent/Absent`,
`notificationPresent/Absent`, `deviceState` (screen/unlocked/
charging), `packageInstalled/Absent`, `configRevision`; a
postcondition or guard may also use `{"kind":"state","state":…}`.

Detection honesty: a state counts as detected only when its
predicate holds through a *verifiable* source. Coarse
usage-derived foreground, a disabled accessibility service, or
a missing notification listener make predicates unverifiable,
and the executor refuses to run blind: unknown state aborts
(`playbook_unknown_state`), and a required postcondition whose
source is unavailable refuses *before* the action
(`playbook_unverifiable`). Absence is held to the same standard:
a truncated or redaction-filtered accessibility/semantic
snapshot, and notification detail that is capped (top-50
`byPackage`) or hidden/policy-filtered, can prove presence but
never absence, and a not-found `*Present` predicate over such
sources is not verified false either — both are unverifiable
when the target is not found in a truncated/filtered source. Overlapping predicates are resolved
deterministically: the expected state first — before the goal,
so a verified step to a non-goal state whose detect overlaps
the goal's continues the workflow instead of declaring the goal
reached — then the entry state (entry wins an entry/goal
overlap at the start), then the first declared detected state
with outgoing transitions; extra detected states are reported,
not fatal. An expected state that does not detect is a
mismatch abort, never a goal shortcut.

## Execution

`playbookRun {id, dryRun?, inputs?, idempotencyKey?,
rollbackOnFailure?}`:

- **Dry-run** validates, resolves inputs, detects the current
  state, and reports planned transitions, gate blocks and
  per-transition grant denials. It executes nothing and writes
  no run record. Dry-run cells are safe-mode and read-only
  allowed; real runs are not. Dry-run also works on inactive
  definitions, which is how a changed revision is reviewed
  before re-activation — but an inactive definition is untrusted
  shared-storage config, so inactive dry-run (and inactive
  machine status) reports the document and the caller's own
  grant denials only: no live detection, gate probing or journal
  derivation through its predicates (`detectionSkipped` /
  `derivationSkipped: "inactive"`). Detection for activated
  definitions runs only through grant-filtered surfaces:
  device state needs the presence read and package presence
  needs `packageInfo`, otherwise those predicates are
  unverifiable rather than oracles.
- **Authority is all-or-nothing up front and rechecked per
  transition.** Before the first step, every inner action,
  rollback action, resolution read and detection surface is
  checked against the caller's grants; any denial refuses the
  whole run (`playbook_grant_denied`). Each inner dispatch then
  re-runs the full actor pipeline — classification, grants,
  token rules, read-only, safe mode, policy, presence — under a
  playbook actor delegating to the originating actor (N1), with
  a fresh execution identity per inner dispatch. A playbook can
  never do anything its caller could not do directly.
- **Gates**: definition `gates` (`requireScreenOn`,
  `requireUnlocked`, `forbidInHand`) are checked before the run
  and before every transition; policy families `playbook` /
  `appStateMachine` (target selector `id`) gate the outer
  command and every inner dispatch, including `dryRunFirst`
  bindings; input injection additionally passes the presence
  gate inside the inner command.
- **Bounds**: `maxSteps`, run timeout, per-transition
  postcondition timeout/poll interval. One execution at a time
  process-wide; a concurrent real execution returns
  `playbook_busy`.
- **Idempotency**: with `idempotencyKey`, the same actor + key +
  request digest returns the recorded run (`replayed:true`)
  instead of re-executing; the same key with a different digest
  conflicts (`playbook_idempotency_conflict`). The check runs
  before the execution lock as a fast path and again inside it,
  on both the run and advance paths, so a same-key execution
  that completes while another waits for the lock is replayed,
  never duplicated. Inputs enter the digest only, never the
  stored record.
- **Run records** (`playbookRuns`) keep the full step log:
  from/to, action type, outcome (`verified`,
  `already_satisfied`, `completed_unverified`, `failed`,
  `timeout`), attempts and timestamps. Scoped actors see only
  their own runs; the owner sees all. Substituted rollback
  payloads are stored privately and redacted from summaries.

## Rollback / undo

`playbookRollback {runId, dryRun?}` replays the recorded
rollback actions of completed steps in reverse order through
the same dispatch path (grants rechecked; stored actions
revalidated). It is resumable: already-rolled-back steps are
skipped. `rollbackOnFailure:true` on a run does this
automatically after a failure. Rollback reads **stored run data
only**: the run record pins the definition package (accessibility
target scoping) and each step pins its from-state detect at
execution time, and the shared-storage definition is never
re-read — an edited, replaced or deleted definition cannot
redirect rollback or its verification. Each rollback step is
verified against the pinned from-state detection where that
source is verifiable; otherwise it is reported unverified —
restoration is never claimed without observation. Legacy runs
without pinned data roll back unverified and unscoped.
`selectPage` steps get an implicit rollback to the previously
selected page. Layout and configuration mutations are not in
the action allowlist, so the config undo journal is not
involved. Rollback does not require the definition to still be
active: it is the recovery direction, and its actions came from
a previously activated revision. The substituted rollback action
is validated before the forward action dispatches (and in
dry-run/pre-check for every actor, owner included), so an input
that widens a rollback request refuses the step before anything
acts.

## App state machines

```json
{
  "version": 1,
  "id": "mail-state",
  "title": "Mail state",
  "package": "com.example.mail",
  "entry": "idle",
  "states": [{"id": "idle"}, {"id": "notified"},
             {"id": "opened",
              "detect": {"kind": "foregroundPackage",
                         "packageName": "com.example.mail"}}],
  "transitions": [
    {"from": "idle", "to": "notified",
     "event": {"type": "notificationPosted"}},
    {"from": "notified", "to": "opened",
     "event": {"type": "appLaunched"},
     "action": {"type": "selectPage",
                "request": {"pageId": "home"}}}
  ]
}
```

- `package` is required; states may omit `detect` (event-only
  states); transitions require an `event` and may carry an
  allowlisted `action`, `guard`, `postcondition`,
  `rollbackAction` and `onFailure` as in playbooks.
- Event types are allowlisted (`notificationPosted`,
  `notificationRemoved`, `packageChanged`, `appLaunched`,
  `accessibilityWindow`, `screen`, `userPresent`,
  `interruptionFilter`, `connectivity`, `charging`, `battery`,
  `mediaSession`, `custom`, `configChanged`, `profileChanged`,
  `contextModeChanged`). `match` is scalar equality on at most
  eight fields; content fields (`title`, `text`, `body`,
  `message`, action tokens, coordinates, …) are rejected —
  derivation runs over the journal's stripped payloads only.
- Duplicate `(from, event)` transitions are rejected so
  derivation is deterministic. Events are package-scoped: an
  explicit event `packageName` must match the payload, otherwise
  the payload package must equal the machine package.
- `appStateMachineStatus` is a pure read: it derives the current
  state from the stored cursor plus journal events after it,
  reports any pending action transition, and cross-checks live
  detection where states declare it. It also reports journal
  health: `historyGap`, `lostEvents`, `resetReason`
  (`journal_gap` / `journal_changed` / `revision_changed`),
  `resetRequired`, and any guard-blocked transition. A revision
  change resets derivation to the entry state over the retained
  journal. Inactive machines report activation state only (see
  dry-run above).
- **Journal gaps**: if retention pruning or payload omission
  removed events after an established cursor, derivation from
  that cursor is unsound. Status reports the gap and derives
  best-effort from entry over the retained journal;
  `appStateMachineAdvance` instead resets the cursor to entry
  at the journal head, records a `history_gap_reset` run and
  executes nothing — a pending transition derived past lost
  events is never acted on. The next advance proceeds from the
  clean cursor. A journal-epoch change resets the same way. A
  machine with no established cursor derives over the retained
  journal and reports a pruned head as partial history.
- `appStateMachineAdvance` executes the pending action
  transition through the verified executor (activation pin,
  grants, policy and presence all apply), then moves the cursor
  past the pending event and re-derives passive transitions. A
  failed advance does not move the cursor, so the pending
  transition can be retried. With nothing pending, advance is an
  idempotent no-op that persists the passive cursor — but never
  past a pending, guard-blocked or gapped event. Nothing ever
  executes unattended: no event, schedule or sensor runs a
  machine action without an authorized advance call.

## Grants (G1)

One new named bundle; no existing bundle, `BASE_TOOLS` entry or
schema widens:

| Grant | Covers |
| --- | --- |
| `playbooks.read` (new) | `playbooksList`, `playbookRead`, `playbookValidate`, `appStateMachinesList`, `appStateMachineRead`, `appStateMachineValidate`, `appStateMachineStatus` |
| `command.playbookRun` / `command.playbookRollback` / `command.appStateMachineAdvance` (explicit only) | Execution. Note: boolean selectors do not split explicit grants — `command.playbookRun` covers both dry-run and real runs; use policy (`dryRunFirst`, family `playbook`) to constrain further. Inner actions still need their own grants. |
| `command.playbookSave` / `command.playbookDelete` / machine equivalents (explicit only) | Authoring definitions. Saving never activates. |
| `command.playbookRuns` (explicit only) | Run history (own runs for scoped actors). |
| Activation | Owner UI / owner token only. Explicit `command.playbookActivate` grants and the `commandPlaybooksAdmin` script bucket are inert. |

Script buckets: `commandPlaybooks.read`,
`commandPlaybooks.write`, `commandPlaybooks.run`, inert
`commandPlaybooksAdmin`. Widgets and custom apps are denied
every T9 cell. Registry: 27 new cells (744 total), dry-run
cells safe-mode/read-only, real execution and authoring neither.
