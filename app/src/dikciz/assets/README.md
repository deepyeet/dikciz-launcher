# Bundled home assets

These assets provide the starter home and authoring libraries packaged with the [Dikciz flavour](../README.md). Runtime copies belong to the editable public tree described in the [configuration guide](../../../../docs/dikciz-configuration.md). The [scripting tutorial](../../../../docs/scripting-tutorial.md) explains HTML, Lua and background JavaScript. 
| Path | Runtime role |
| --- | --- |
| `android-sdk/` | Generated pinned public SDK class/member catalogue. Regenerate through `make dikciz-android-sdk`; see [SDK bridge](../../../../docs/android-sdk.md). |
| `config.json` | Complete starter document that `HomeConfigStore` expands into root, page, widget, script and automation files. |
| `web/page-api.js` | Native bridge API injected into HTML widget documents. |
| `chat-model-limits.json` | Exact-ID token limits with source links for chat discovery and automatic model settings. Provider metadata takes precedence. |
| `assistant/skills/` | Immutable built-in guides for writing skills, agents and rules and debugging automations. Owner instructions remain under `/sdcard/Dikciz/assistant/`. |
| `mcp/` | Small documentation resources served from an exact catalog, beginning with [the task index](mcp/index.md). These remain packaged assets rather than editable runtime copies. |
| `widget-library/` | Complete packages that the picker adds as new HTML widgets with their own native grid placement. |
| `apps/` | No bundled custom apps in this fork. Owner-created apps live under `/sdcard/Dikciz/apps/`; see [custom apps](../../../../docs/custom-apps.md). |
| `themes/` | Bundled theme JSON discovered and installed by `DikcizThemeStore`. |
| `fonts/` | Packaged typefaces loaded by `DikcizStyleRenderer`. |
| `licenses/` | Licenses for the packaged fonts. |

Each bundled widget package contains `widget.json`, `index.html`, `style.css` and `script.js`. Manifest IDs must match directory names. `DikcizHtmlWidgetLibrary` validates public copies and skips unreadable entries when listing them. Its bundled ID list explicitly selects which complete document templates to install.

Bundled packages install only when their public target directory is absent. Keep installed user edits intact. The starter configuration has a separate digest and pristine-state check: a new starter replaces a saved one only while that saved home remains untouched. Font selection and theme validation use the same codecs and stores as native edits; the configuration guide owns their schemas and limits.

The starter has one page combining app search, most-used app icons and native dock shortcuts. The widget library contains eight templates: app search, most-used apps, home dashboard, clock/search, quick note, Android app settings, Android display settings and lock screen. Two Lua examples start disabled: low-battery and charge-ready notifications.
