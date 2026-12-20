# Developer manual

Use the documentation search tools to read bounded manual sections. Search collection docs for JavaScript API, Token permission reference or an exact ordinary command name. Read the returned URI with resources/read or search_read; library sections are packaged resources.

WebView: await frecency.command(type, fields) unwraps result; dikciz.request({type,...fields}) returns the envelope. Wait for frecency-ready. selfWidget supplies instance context. Page widget patchState replaces state; app-local patchState merges keys. Page-address helpers do not accept app IDs.

There is no background script runtime (removed in 0.97.0): HTML widgets run only while rendered, and background work belongs in an external app or a remote client.

Every current command has an exact command.<type> token grant. Finite string enum selectors add narrower grants. Read remoteTokens catalog and tool _meta.frecency.command/operationGrants rather than guessing IDs. Existing feature groups remain compatible. Explicit executable-code, shell and credential grants can delegate broad authority. Job wrappers retain caller grants and reject unauthorized nested commands.

docs/javascript-api.md is the HTML-widget WebView bridge only (`window.frecency` inside a rendered widget); it is not a background script runtime and does not run outside the WebView. Public references: https://github.com/psyb0t/dikciz-launcher/blob/main/docs/developer-manual.md, docs/javascript-api.md and docs/token-permissions.md. Installed schemas remain authoritative for this build.
