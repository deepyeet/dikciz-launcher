# Owner skills, agents and rules

Bundled guides for HTML widgets, Lua/JavaScript and custom apps are available as @builtin/dikciz-write-widget/SKILL.md, @builtin/dikciz-write-script/SKILL.md and @builtin/dikciz-write-app/SKILL.md. Load one with assistantLibrary action loadSkill and its exact name.

Files live under /sdcard/Frecency/assistant. Optional AGENTS.md, CLAUDE.md and SOUL.md guide external agents. rules/*.md load with their scope metadata. They cannot override executor permissions. Skills are skills/NAME/SKILL.md with YAML name and description, then Markdown instructions. Names match their directory, lowercase letters/digits/hyphens, at most 64 characters. Descriptions are at most 1024 characters. Supporting references/scripts/assets load on demand and do not execute merely by reading them.

assistantLibrary, MCP frecency_assistant_library: action list returns metadata and relative paths; action read requires path and returns text. Action loadSkill takes the exact enabled skill name and returns its text, directory and revision. External agents load skills with loadSkill and read supporting files with read. The catalog is read fresh on each call. Entry sha256 revisions change with instruction content; re-read a loaded skill after its revision changes. Missing shared-storage access returns file_access_denied with permission guidance.

agents/NAME.md has name, description, optional readOnly, tools, disallowedTools and model, then its prompt. Named agents are instruction files for external agent harnesses; the launcher does not run them. tools/disallowedTools use exact Frecency MCP names and describe the intended narrowing; enforcement belongs to the harness and to token grants. model, contextTokens, maxOutputTokens, maximumRounds, timeoutMilliseconds and reasoning are advisory budgets for the harness.

Portable directories within assistant: .agents/skills, .claude/skills, .hermes/skills, .agents/agents, .claude/agents, .agents/rules and .claude/rules. Scalar, quoted and indented block/list front matter is supported; complex harness configurations are not. Duplicate identities, malformed metadata, executable hooks, permission modes, MCP definitions, YAML tags/anchors, symlinks and escaped paths reject clearly. Path scopes guide the model; use read-only mode/token grants for enforced boundaries.

Bounds: 512 files, 128 entries, 12 directory levels, 64 KiB per file, 512 KiB instruction data and 128 KiB injected owner instructions/catalog. Context-budget checks still apply. Keep secrets out. Install files through authorized file writes. Encrypted backups include the entire assistant directory. Read the full assistant-library guide through documentation search for examples and compatibility limits.


For native editing and revision-checked writes, read [instruction management](frecency://docs/guides/assistant-manager).
