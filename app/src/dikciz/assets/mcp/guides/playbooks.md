# Playbooks and app state machines

Playbooks are multi-step verified workflows; app state machines
are per-app states advanced by journal events. Definitions are
JSON on shared storage (`Dikciz/playbooks/<id>.json`,
`Dikciz/app-state-machines/<id>.json`), inert until the owner
activates the exact revision (Settings > Automation > Playbooks
or owner token). Any edit deactivates. Saving never activates;
save/delete need `expectedRevision` compare-and-swap.

Workflow: `dikciz_playbooks_list` / `dikciz_playbook_read` to
inspect, `dikciz_playbook_validate` to check a document,
`dikciz_playbook_run` with `dryRun:true` to see detected state,
planned transitions, gate blocks and grant denials without
acting (works inactive and in safe mode), then a real run once
activated. A real run detects state before every step, aborts
on unknown state, refuses unverifiable postconditions before
acting, and records a full step log (`dikciz_playbook_runs`).
Use `idempotencyKey` to make retries return the recorded run
instead of re-executing. `dikciz_playbook_rollback` replays
recorded rollback actions in reverse, resumably; steps without
a rollback action are reported, never faked.

Actions are a closed allowlist, each `{"type":…,"request":{…}}`:
`accessibilityAction` (click/longClick/focus/clearFocus/
scrollForward/scrollBackward/setText/select with a text,
contentDescription or viewIdResourceName target),
`appAction` launch/appInfo, `selectPage`,
`notificationManage` dismiss/snooze by package, and bounded
`wait`. Shell, intents, config, token, privileged and layout
actions are rejected. Inputs are typed and bounded, substituted
only into action request fields, and revalidated after
substitution. Every inner action needs the caller's own grants
(all-or-nothing pre-check, rechecked per transition through the
full pipeline), plus policy and presence gates; a playbook can
never exceed its caller.

App state machines: `dikciz_app_state_machine_status` derives
the current state from journal events (pure read, package-scoped,
content match fields rejected). Passive transitions apply
automatically in derivation; an action-bearing transition stays
pending until `dikciz_app_state_machine_advance` executes it
verified and moves the cursor. A failed advance leaves the
cursor unmoved for retry. Nothing executes unattended.

Grants: `playbooks.read` covers list/read/validate/status only.
Run, rollback, advance, authoring and run history are explicit
`command.playbook*` / `command.appStateMachine*` grants;
activation is owner-only and explicit activation grants are
inert for scoped tokens.
