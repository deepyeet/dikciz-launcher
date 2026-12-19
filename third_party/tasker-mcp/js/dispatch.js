// SPDX-License-Identifier: MIT
// Copyright (c) 2026 Max Hogan (pmaxhogan/tasker-mcp, pinned
// e45e576e2392841e6f1e2101c201fb9208aa6774). Vendored and modified
// for Frecency tranches T-B/T-C; see third_party/tasker-mcp/NOTICE.
// TaskerMCP.Dispatch, step 1 (JavaScriptlet).
//
// Authenticates the request, parses the JSON body, and either answers it
// directly (sets status/body/ctype and route = "respond") or sets `route` plus
// arg_* locals for the Tasker actions that follow in the task. Lower-case
// variables declared here with `var` flow back into the task as %name.
//
// Tasker exposes the HTTP Request event's locals as plain JS variables:
// http_request_method, http_request_path, http_request_body, and the array
// http_request_headers ("name:value" strings).

var status = "500";
var ctype = "application/json";
var body = "";
var route = "respond";
var arg_task = "";
var arg_par1 = "";
var arg_par2 = "";
var arg_name = "";
var arg_value = "";
var arg_passthrough = "";
var arg_debug = "0";
var arg_t0 = String(Date.now());

function reply(code, obj) {
  status = String(code);
  body = JSON.stringify(obj);
  route = "respond";
}

function readLocal(fn) {
  try {
    var v = fn();
    if (v === undefined || v === null) return "";
    v = String(v);
    // An unset Tasker variable can surface as its own literal name.
    return /^%[a-z_]+$/.test(v) ? "" : v;
  } catch (_e) {
    return "";
  }
}

function headerList() {
  try {
    return http_request_headers || [];
  } catch (_e) {
    return [];
  }
}

function authorized(token) {
  var hs = headerList();
  for (var i = 0; i < hs.length; i++) {
    var m = /^\s*authorization\s*:\s*bearer\s+(\S+)\s*$/i.exec(String(hs[i]));
    if (m && m[1] === token) return true;
  }
  return false;
}

var GLOBAL_NAME = /^[A-Za-z][A-Za-z0-9_]*$/;

// Tasker's HTTP server listens on every interface and has no bind-address
// setting, so loopback-only is enforced here, unconditionally: a caller
// that is not localhost is refused before the token is checked. The
// upstream %TaskerMCP_AllowRemote bypass is removed in this vendored
// copy; there is no remote-access switch.
var LOOPBACK = /^(127\.0\.0\.1|::1|::ffff:127\.0\.0\.1|localhost)$/i;

function remoteAddress() {
  var ip = readLocal(function () {
    return http_request_ip_address_v4;
  });
  if (!ip)
    ip = readLocal(function () {
      return local("http_request_ip_address_v4");
    });
  return ip;
}

function main() {
  var ip = remoteAddress();
  if (!LOOPBACK.test(ip))
    return reply(403, {
      error:
        "loopback only (caller " + (ip || "unknown") + ")",
    });
  var token = readLocal(function () {
    return global("TaskerMCP_Token");
  });
  if (!token)
    return reply(503, { error: "TaskerMCP_Token is not set: run the TaskerMCP.Setup task" });
  if (!authorized(token)) return reply(401, { error: "unauthorized" });

  var method = readLocal(function () {
    return http_request_method;
  }).toUpperCase();
  var path =
    readLocal(function () {
      return http_request_path;
    }).replace(/\/+$/, "") || "/";
  var raw = readLocal(function () {
    return http_request_body;
  });
  var req = {};
  var isXml = path === "/import" || path === "/config";
  if (raw && !isXml) {
    try {
      req = JSON.parse(raw);
    } catch (e) {
      return reply(400, { error: "body is not valid JSON: " + e.message });
    }
    if (req === null || typeof req !== "object") req = {};
  }

  var key = method + " " + path;
  switch (key) {
    case "GET /ping":
      return reply(200, {
        ok: true,
        project: global("TaskerMCP_Version") || "",
        tasker: global("TaskerMCP_TaskerVersion") || "",
        device: global("DEVMOD") || "",
      });
    case "GET /backup":
      route = "backup";
      return;
    case "GET /list":
      route = "list";
      return;
    case "POST /import":
      // Asset v2 (T-C): only /import and /config are re-added.
      // Frecency's write gate/prefix/snapshot/diff checks run
      // before this is ever called; phone-side, the token plus
      // loopback is the boundary, as documented.
      if (!raw) return reply(400, { error: "empty import body" });
      route = "import";
      return;
    case "POST /config":
      if (raw.indexOf("<TaskerData") < 0)
        return reply(400, { error: "config body must be TaskerData XML" });
      route = "config";
      return;
    case "POST /run":
      return reply(405, { error: "route disabled in the Frecency vendored asset" });
    case "POST /stop":
      return reply(405, { error: "route disabled in the Frecency vendored asset" });
    case "POST /vars/get":
      return reply(405, { error: "route disabled in the Frecency vendored asset" });
    case "POST /vars/set":
      return reply(405, { error: "route disabled in the Frecency vendored asset" });
    case "POST /vars/list":
      route = "varlist";
      return;
    case "POST /profile":
      return reply(405, { error: "route disabled in the Frecency vendored asset" });
    case "POST /command":
      return reply(405, { error: "route disabled in the Frecency vendored asset" });
    case "POST /token/rotate":
      route = "rotate";
      return;
    case "GET /runlog":
      route = "runlog";
      return;
    default:
      return reply(404, { error: "no route " + key });
  }
}

try {
  main();
} catch (e) {
  reply(500, { error: "dispatch failed: " + e.message });
}
