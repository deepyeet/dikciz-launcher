// SPDX-License-Identifier: MIT
// Copyright (c) 2026 Max Hogan (pmaxhogan/tasker-mcp, pinned
// e45e576e2392841e6f1e2101c201fb9208aa6774). Vendored and modified
// for Frecency read-only tranche T-B; see third_party/tasker-mcp/NOTICE.
// TaskerMCP.Setup, after two Tasker Function GenerateUUID() calls that leave
// their results in %mcp_uuid1 and %mcp_uuid2 (UUID.randomUUID, SecureRandom).
//
// Builds a 64 hex character bearer token and stores it in %TaskerMCP_Token.
// The upstream emulator branch that wrote the token to shared storage
// is removed in this vendored copy: the token is never written to a
// file. Any failure lands in %TaskerMCP_SetupError so it
// is visible in the Tasker VARS tab.

var mcp_setup_error = "";
try {
  var mcp_new = (String(local("mcp_uuid1")) + String(local("mcp_uuid2")))
    .replace(/-/g, "")
    .toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(mcp_new)) throw new Error("bad uuid output: " + mcp_new);
  setGlobal("TaskerMCP_Token", mcp_new);
  setGlobal("TaskerMCP_Version", "1-frecency-ro1");
  setGlobal("TaskerMCP_SetupError", "");
} catch (e) {
  mcp_setup_error = String(e && e.message ? e.message : e);
  setGlobal("TaskerMCP_SetupError", mcp_setup_error);
}
