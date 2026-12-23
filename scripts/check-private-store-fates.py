#!/usr/bin/env python3
"""Fail when a private store has no backup fate (P3b-S1).

P3B-D0 found ~25 private stores that no disposition table named.
This check stops that recurring: it collects every store the
dikciz sources can create and requires each one to appear in
app/src/testDikcizDebug/resources/private-store-fates-v1.json
with a fate class from E6-ADJUDICATION-WINDOW section 2.2
(IN / FULL / HISTORY / NAME / OUT), or in its notStores list
with a reason (bundled assets and the like). A NAME store must
carry one of the fixed manifest IDs. A registry entry that no
longer appears in the sources fails too, unless marked
"future": true (stores ruled on before they exist) or
"legacy": true (directories current code only preserves).

Registry rows are keyed by (location, name): the same file name
in two locations is two distinct stores with possibly distinct
fates (``filesDir/logs`` vs ``configTree/logs``; the private
``filesDir/control/remote-auth.json`` NAME row vs the legacy
``configTree/control/remote-auth.json`` OUT row), and the same
store named by two path spellings (``audit-keys.json`` under a
``control`` directory vs ``control/audit-keys.json`` under
``filesDir``) is one row, not two. A collected store whose
location is known must match a row at that location (or under
it); a name-only sighting (a bare ``.json`` literal) matches any
row with that name, but cannot by itself keep two same-name
rows alive -- distinct rows each need a located sighting.

Collection is whole-file and multiline-aware, and follows the
idioms a new store could hide behind:

  * string literals / templates / concatenations ending in
    .json, .db or .sqlite, with constants resolved across
    files (``Obj.CONST``, ``"control/" + FILE_NAME``,
    ``"control/$FILE_NAME"``, split declarations);
  * ``File(parent, child)`` where the parent's location is
    inferred (filesDir, cacheDir and friends, ``getDir``,
    variables assigned from those, ``configurationDirectory``
    / ``privateDirectory``-style names, nested ``File``);
  * ``resolve`` / ``resolveSibling`` / ``Path.of`` /
    ``Paths.get`` children;
  * ``getDir(name, ...)`` (creates ``app_<name>``),
    ``getExternalFilesDir`` / ``getExternalCacheDir`` names;
  * ``getSharedPreferences`` / ``deleteSharedPreferences``
    names (literal or constant, multiline);
  * database names (``SQLiteOpenHelper`` constructor,
    ``getDatabasePath``, ``openOrCreateDatabase``,
    ``deleteDatabase``);
  * Android Keystore aliases (``KeyGenParameterSpec.Builder``,
    ``getKey`` / ``containsAlias`` / ``deleteEntry`` /
    ``setKeyAlias`` arguments);
  * ``*_DIRECTORY*`` / ``*_DIR`` / ``*_FILE*`` / ``*_MARKER`` /
    ``*PREFERENCES`` string constants.

A new private file, preferences name, database or keystore
alias therefore needs a registry entry in the same change; an
unlisted one fails here with file and line instead of being
silently exported or silently dropped by a future backup
format. Dynamic children (``"$id.json"``) are not stores by
themselves: the directory that holds them is the registered
store, and a wholly dynamic name cannot be fate-checked --
name it with a constant.
"""

import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SOURCES = ROOT / "app/src/dikciz/kotlin"
REGISTRY = (
    ROOT
    / "app/src/testDikcizDebug/resources/private-store-fates-v1.json"
)

CLASSES = {"IN", "FULL", "HISTORY", "NAME", "OUT"}
# Fixed reEnrolmentManifest IDs (WINDOW section 2.2C). Every
# text in the manifest is a constant from this list.
MANIFEST_IDS = {
    "bridges",
    "privileged",
    "dataSurface",
    "policy",
    "searchProviders",
    "lifecycle",
    "gesturePins",
    "ports",
    "tsnet",
    "agentCards",
    "activationPins",
    "accessTokens",
    "taskerConnection",
    "auditRetention",
}

# Parent-expression tokens that pin a location. Order matters:
# more specific names first.
LOCATION_TOKENS = [
    ("appPrivateFilesDir", "filesDir"),
    ("privateDirectory", "filesDir"),
    ("noBackupFilesDir", "noBackupFilesDir"),
    ("externalCacheDir", "externalCacheDir"),
    ("codeCacheDir", "codeCacheDir"),
    ("cacheDir", "cacheDir"),
    ("filesDir", "filesDir"),
    ("dataDir", "appData"),
    ("legacyConfigurationDirectory", "configTree"),
    ("configurationDirectory", "configTree"),
    ("sharedStorageRoot", "sharedRoot"),
]

STORE_SUFFIXES = (".json", ".db", ".sqlite")
# Atomic-write siblings of a registered store, not stores.
SIBLING_SUFFIXES = (".tmp", ".bak", ".new", ".lock", ".xml")
PATH_LIKE = re.compile(r"[A-Za-z0-9_.\-/]+")
IDENT = r"[A-Za-z_][A-Za-z0-9_]*"
STRING_LITERAL = re.compile(r'"([^"\\]*(?:\\.[^"\\]*)*)"')
CONSTANT_DECL = re.compile(
    r"\b(?:const\s+)?val\s+(" + IDENT + r")\s*"
    r"(?::\s*String\s*)?=\s*"
)
TEMPLATE_REF = re.compile(
    r"\$\{?\s*(?:(" + IDENT + r")\.)?(" + IDENT + r")\s*\}?"
)


_TOKEN = re.compile(
    r'"""(?:.|\n)*?(?:"""|\Z)'
    r'|"(?:\\.|[^"\\\n])*"'
    r"|//[^\n]*"
    r"|/\*(?:.|\n)*?(?:\*/|\Z)"
)


def strip_comments(text):
    """Blank out // and /* */ comments, preserving offsets.

    String literals (including templates) are kept verbatim;
    triple-quoted strings are blanked (SQL/JS payloads are not
    store names and their quotes would confuse the scan).
    """
    def blank(match):
        token = match.group(0)
        if token.startswith('"') and not token.startswith('"""'):
            return token
        return "".join(
            "\n" if char == "\n" else " " for char in token
        )

    return _TOKEN.sub(blank, text)


def balanced(text, start):
    """Index just past the bracket matching text[start]."""
    pairs = {"(": ")", "[": "]", "{": "}"}
    opening = text[start]
    closing = pairs[opening]
    depth = 0
    i = start
    while i < len(text):
        char = text[i]
        if char == '"':
            match = STRING_LITERAL.match(text, i)
            i = match.end() if match else i + 1
            continue
        if char == opening:
            depth += 1
        elif char == closing:
            depth -= 1
            if depth == 0:
                return i + 1
        i += 1
    return len(text)


def split_args(text):
    """Split a call argument list on top-level commas."""
    args = []
    depth = 0
    start = 0
    i = 0
    while i < len(text):
        char = text[i]
        if char == '"':
            match = STRING_LITERAL.match(text, i)
            i = match.end() if match else i + 1
            continue
        if char in "([{":
            depth += 1
        elif char in ")]}":
            depth -= 1
        elif char == "," and depth == 0:
            args.append(text[start:i])
            start = i + 1
        i += 1
    tail = text[start:].strip()
    if tail:
        args.append(tail)
    return [arg.strip() for arg in args]


class Sources:
    """Parsed source tree: constants, variables, locations."""

    def __init__(self, root):
        self.files = {}
        for path in sorted(root.rglob("*.kt")):
            self.files[path] = strip_comments(
                path.read_text(encoding="utf-8", errors="ignore")
            )
        # (file, name) -> raw initializer expression text
        self.decls = {}
        # name -> set of files declaring it (for cross-file use)
        self.decl_files = {}
        for path, text in self.files.items():
            for match in CONSTANT_DECL.finditer(text):
                name = match.group(1)
                expr = self._initializer(text, match.end())
                if expr is None:
                    continue
                self.decls[(path, name)] = expr
                self.decl_files.setdefault(name, set()).add(path)
        self.decls_by_file = {}
        for (decl_path, name), expr in self.decls.items():
            self.decls_by_file.setdefault(decl_path, []).append(
                (name, expr)
            )
        self._resolved = {}
        self._resolved_global = {}
        self._resolving = set()
        # (file, variable) -> location string, inferred below
        self.var_locations = {}
        self._infer_var_locations()

    @staticmethod
    def _initializer(text, start):
        """Expression text after `=`, up to the declaration end.

        A string expression continues across lines while it ends
        with `+` or the next line starts with `+`; anything else
        ends at the newline. Returns None for non-string
        initializers that cannot name a store.
        """
        end = text.find("\n", start)
        if end < 0:
            end = len(text)
        expr = text[start:end].strip()
        while True:
            following = text[end + 1:].split("\n", 1)[0].strip()
            if expr.endswith("+") or following.startswith("+"):
                end = text.find("\n", end + 1)
                if end < 0:
                    end = len(text)
                expr = expr + " " + following
            else:
                break
        if not expr or not (
            expr[0] == '"' or re.match(IDENT, expr)
        ):
            return None
        # Calls, numbers, lambdas etc. cannot be resolved to a
        # store name here; File(...) assignments are handled by
        # location inference, not constant resolution.
        if re.match(IDENT + r"\s*\(", expr) and not re.match(
            IDENT + r"(\." + IDENT + r")?\s*(\+|$)", expr
        ) and not expr.startswith(("setOf(", "listOf(")):
            return None
        return expr

    def resolve_constant(self, path, name, qualifier=None):
        """Resolved string value of a constant, or None.

        Same-file declarations win; a cross-file name resolves
        only when every declaration agrees on one value (a
        qualified ``Obj.NAME`` still resolves by name, since
        store constants are uniquely named in practice and a
        disagreement fails closed to None).
        """
        key = (path, name)
        if key in self._resolved:
            return self._resolved[key]
        if key in self._resolving:
            return None
        if key not in self.decls and name in self._resolved_global:
            return self._resolved_global[name]
        candidates = []
        if key in self.decls:
            candidates = [path]
        else:
            candidates = sorted(self.decl_files.get(name, ()))
        values = set()
        self._resolving.add(key)
        for candidate in candidates:
            expr = self.decls.get((candidate, name))
            if expr is not None:
                value = self.resolve_expr(candidate, expr)
                if value is not None:
                    values.add(value)
        self._resolving.discard(key)
        result = values.pop() if len(values) == 1 else None
        self._resolved[key] = result
        if key not in self.decls:
            self._resolved_global[name] = result
        return result

    def resolve_expr(self, path, expr):
        """Resolve a string expression to a literal, or None.

        Handles literals, templates (``$CONST`` / ``${Obj.CONST}``),
        concatenation with ``+`` across lines, parentheses and
        constant references. A dynamic part (unknown identifier)
        yields a ``*`` placeholder segment so callers can still
        use the static prefix/suffix; a wholly dynamic
        expression yields None.
        """
        expr = expr.strip().rstrip(",")
        if not expr:
            return None
        parts = []
        i = 0
        saw_static = False
        expect_operand = True
        while i < len(expr):
            char = expr[i]
            if char.isspace():
                i += 1
                continue
            if char == "+":
                if expect_operand:
                    return None
                expect_operand = True
                i += 1
                continue
            if not expect_operand:
                return None
            if char == '"':
                match = STRING_LITERAL.match(expr, i)
                if not match:
                    return None
                value = self._expand_template(path, match.group(1))
                if value is None:
                    parts.append("*")
                else:
                    parts.append(value)
                    saw_static = True
                i = match.end()
            elif char == "(":
                end = balanced(expr, i)
                value = self.resolve_expr(path, expr[i + 1:end - 1])
                if value is None:
                    parts.append("*")
                else:
                    parts.append(value)
                    saw_static = True
                i = end
            else:
                match = re.match(
                    r"(?:(" + IDENT + r")\.)?(" + IDENT + r")",
                    expr[i:],
                )
                if not match:
                    return None
                value = self.resolve_constant(
                    path, match.group(2), match.group(1)
                )
                if value is None:
                    parts.append("*")
                else:
                    parts.append(value)
                    saw_static = True
                i += match.end()
            expect_operand = False
        if expect_operand or not saw_static:
            return None
        return "".join(parts)

    def _expand_template(self, path, literal):
        """Expand $CONST refs; None if any part is dynamic."""
        if "$" not in literal:
            return literal
        out = []
        i = 0
        for match in TEMPLATE_REF.finditer(literal):
            out.append(literal[i:match.start()])
            value = self.resolve_constant(
                path, match.group(2), match.group(1)
            )
            if value is None:
                return None
            out.append(value)
            i = match.end()
        out.append(literal[i:])
        return "".join(out)

    # -- location inference -------------------------------------

    def _infer_var_locations(self):
        """Map variables to locations from their assignments.

        ``val control = File(filesDir, "control")`` makes
        ``control`` mean filesDir/control in that file, so a
        later ``File(control, "audit-keys.json")`` is located.
        Iterates to a fixed point for chained assignments.
        """
        pattern = re.compile(
            r"\bval\s+(" + IDENT + r")\s*(?::[^=]+)?=\s*"
        )
        for _ in range(4):
            changed = False
            for path, text in self.files.items():
                for match in pattern.finditer(text):
                    name = match.group(1)
                    if (path, name) in self.var_locations:
                        continue
                    rest = text[match.end():match.end() + 400]
                    head = rest.lstrip()
                    if not (
                        head.startswith(
                            ("File(", "java.io.File(", "by lazy")
                        )
                        or "getDir(" in head[:200]
                        or any(
                            token in head[:120]
                            for token, _ in LOCATION_TOKENS
                        )
                        or re.match(
                            IDENT + r"(?:\.parentFile)?\s*(?:\n|$)",
                            head,
                        )
                    ):
                        continue
                    location = self._assigned_location(path, rest)
                    if location:
                        self.var_locations[(path, name)] = location
                        changed = True
            if not changed:
                break

    def _assigned_location(self, path, rest):
        rest = rest.lstrip()
        # by lazy { ... } / run { ... } wrappers: look inside.
        lazy = re.match(r"by\s+lazy\s*\{", rest)
        if lazy:
            rest = rest[lazy.end():].lstrip()
        file_call = re.match(r"(?:java\.io\.)?File\s*\(", rest)
        if file_call:
            end = balanced(rest, file_call.end() - 1)
            args = split_args(rest[file_call.end():end - 1])
            return self.file_location(path, args)
        get_dir = re.search(r"\bgetDir\s*\(", rest[:200])
        if get_dir and rest[:get_dir.start()].strip() in (
            "", "context.", "applicationContext.",
        ):
            return self.get_dir_location(path, rest, get_dir)
        for token, location in LOCATION_TOKENS:
            if re.match(
                r"(?:[\w.]+\.)?" + token + r"\b", rest
            ):
                return location
        ident = re.match(IDENT + r"\b", rest)
        if ident:
            location = self.var_locations.get(
                (path, ident.group(0))
            )
            if location and rest[ident.end():].startswith(
                ".parentFile"
            ) and "/" in location:
                return location.rsplit("/", 1)[0]
            return location
        return None

    def get_dir_location(self, path, text, match):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if not args:
            return None
        value = self.resolve_expr(path, args[0])
        if value and "*" not in value:
            return "appData/app_" + value
        return None

    def parent_location(self, path, expr):
        """Location a parent expression denotes, or None."""
        expr = expr.strip()
        file_call = re.match(r"(?:java\.io\.)?File\s*\(", expr)
        if file_call:
            end = balanced(expr, file_call.end() - 1)
            args = split_args(expr[file_call.end():end - 1])
            return self.file_location(path, args)
        get_dir = re.search(r"\bgetDir\s*\(", expr)
        if get_dir:
            return self.get_dir_location(path, expr, get_dir)
        for token, location in LOCATION_TOKENS:
            if re.search(r"\b" + token + r"\b", expr):
                return location
        # A bare variable (or this.field) with a known location.
        ident = re.fullmatch(
            r"(?:this\.)?(" + IDENT + r")", expr
        )
        if ident:
            return self.var_locations.get((path, ident.group(1)))
        # receiver.parentFile / receiver.path style: the
        # receiver's location is the best available answer.
        parent_file = re.fullmatch(
            r"(.+)\.parentFile(?:\s*\?:.*)?", expr, re.DOTALL
        )
        if parent_file:
            base = self.parent_location(path, parent_file.group(1))
            if base and "/" in base:
                return base.rsplit("/", 1)[0]
            return base
        return None

    def file_location(self, path, args):
        """Location of File(parent, child) / File(child)."""
        if len(args) >= 2:
            parent = self.parent_location(path, args[0])
            resolved = child_path(self, path, args[1])
            location, child = resolved if resolved else (None, None)
            if location and child and "*" not in child:
                return join_location(location, child)
            if parent and child and "*" not in child:
                return join_location(parent, child)
            return location or parent
        if len(args) == 1:
            child = self.resolve_expr(path, args[0])
            if child and child.startswith("/"):
                return None
        return None


def join_location(parent, child):
    child = child.strip("/")
    if not child:
        return parent
    # $configurationDirectoryName expands to the config tree
    # root itself; resolve_expr leaves it dynamic, handled by
    # callers before joining. A literal Frecency/Dikciz segment
    # under the shared root is the config tree.
    if parent == "sharedRoot" and child.split("/")[0] in (
        "Frecency", "Dikciz",
    ):
        rest = "/".join(child.split("/")[1:])
        return "configTree" + ("/" + rest if rest else "")
    return parent + "/" + child


def normalize_store(location, raw):
    """(location, name) for a collected path, or None.

    ``raw`` may be a relative path: leading segments extend the
    location, the last segment is the store name. Atomic-write
    sibling suffixes fold back to their store. A dynamic ``*``
    segment truncates: ``rollback/*`` registers ``rollback``,
    ``*.json`` registers nothing (the holding directory is the
    store).
    """
    raw = raw.strip()
    if not raw or raw.startswith("/") or raw in (".", ".."):
        return None
    if not PATH_LIKE.fullmatch(raw.replace("*", "x")):
        return None
    segments = [s for s in raw.split("/") if s not in ("", ".")]
    if not segments or ".." in segments:
        return None
    # A template for the config-tree root name.
    if segments[0] == "*":
        return None
    kept = []
    for segment in segments:
        if "*" in segment:
            break
        kept.append(segment)
    if not kept:
        return None
    name = kept[-1]
    for suffix in SIBLING_SUFFIXES:
        if name.endswith(suffix) and len(name) > len(suffix):
            base = name[:-len(suffix)]
            # shared_prefs/<name>.xml is the preferences store;
            # <store>.bak/.tmp/.new/.lock is its sibling.
            if suffix == ".xml" or base.endswith(STORE_SUFFIXES):
                name = base
            break
    if name in (".json", ".db", ".sqlite"):
        return None
    if name in ("Frecency", "Dikciz"):
        # The config-tree root name, wherever it is staged.
        return ("sharedRoot", name)
    if location and kept[:-1]:
        location = join_location(location, "/".join(kept[:-1]))
    elif kept[:-1]:
        # Unlocated path literal: keep the directory segments
        # as a relative location so control/x and x stay
        # distinguishable until a located sighting pins them.
        location = "/".join(kept[:-1])
    return (location, name)


def collect(root=SOURCES):
    """Map (location|None, name) -> first (file, line)."""
    sources = Sources(root)
    found = {}

    def add(location, raw, path, offset):
        if raw is None:
            return
        store = normalize_store(location, raw)
        if store is None:
            return
        line = sources.files[path].count("\n", 0, offset) + 1
        found.setdefault(store, (path, line))

    for path, text in sources.files.items():
        collect_file(sources, path, text, add)
    # A relative sighting (control/keys.json from a bare
    # literal) is the same store as its located sighting
    # (filesDir/control/keys.json), not a second store.
    located = {
        (location, name)
        for location, name in found if location
    }
    return {
        key: value for key, value in found.items()
        if not (
            key[0] and any(
                name == key[1]
                and location.endswith("/" + key[0])
                for location, name in located
            )
        )
    }


def collect_file(sources, path, text, add):
    # 1. Bare store literals anywhere (templates expanded).
    for match in STRING_LITERAL.finditer(text):
        literal = match.group(1)
        if "$" in literal:
            expanded = sources._expand_template(path, literal)
            if expanded is None:
                continue
            literal = expanded
        if literal.endswith(STORE_SUFFIXES):
            add(None, literal, path, match.start())

    # 2. Store-naming constants.
    for name, expr in sources.decls_by_file.get(path, ()):
        if name.startswith(("ERROR_", "KEY_", "FIELD_", "STORAGE_")):
            continue
        if not (
            name == "DIRECTORY_NAME"
            or name.endswith((
                "_DIRECTORY_NAME", "_DIRECTORY", "_DIR",
                "_FILE_NAME", "_FILE", "_MARKER", "PREFERENCES",
            ))
            or name == "FILE_NAME"
        ):
            continue
        value = sources.resolve_expr(path, expr)
        if name.endswith("_FILE") and value and \
                "." not in value and "/" not in value:
            continue
        if value and value != "directory":
            offset = text.find(name)
            add(None, value, path, max(offset, 0))

    # 2b. Config-tree root sets (legacy roots included).
    for name, expr in sources.decls_by_file.get(path, ()):
        if not name.endswith("ROOTS"):
            continue
        for literal in STRING_LITERAL.findall(expr):
            add("configTree", literal, path, max(text.find(name), 0))

    # 3. File(parent, child) constructions, multiline.
    for match in re.finditer(r"(?:java\.io\.)?\bFile\s*\(", text):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if len(args) >= 2:
            parent = sources.parent_location(path, args[0])
            child = child_path(sources, path, args[1])
            if child is not None:
                location, raw = child
                add(
                    location if location else parent,
                    raw, path, match.start(),
                )
        elif len(args) == 1:
            child = child_path(sources, path, args[0])
            if child is not None:
                location, raw = child
                if raw and not raw.startswith("/"):
                    add(location, raw, path, match.start())

    # 4. resolve / resolveSibling / Path.of / Paths.get.
    for match in re.finditer(
        r"\.(resolve|resolveSibling)\s*\(", text
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if not args:
            continue
        receiver = text[max(0, match.start() - 120):match.start()]
        location = None
        # The token nearest the receiver end wins: in
        # context.filesDir.resolve(...) that is filesDir, not
        # a cacheDir mentioned on a previous line.
        best = -1
        for token, loc in LOCATION_TOKENS:
            for hit in re.finditer(r"\b" + token + r"\b", receiver):
                if hit.start() > best:
                    best = hit.start()
                    location = loc
        if location is None:
            ident = re.search(r"(" + IDENT + r")\s*$", receiver)
            if ident:
                location = sources.var_locations.get(
                    (path, ident.group(1))
                )
        child = child_path(sources, path, args[0])
        if child is not None:
            child_location, raw = child
            add(
                child_location if child_location else location,
                raw, path, match.start(),
            )
    for match in re.finditer(
        r"\b(?:Path\.of|Paths\.get)\s*\(", text
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if len(args) >= 2:
            parent = sources.parent_location(path, args[0])
            for arg in args[1:]:
                child = child_path(sources, path, arg)
                if child is not None:
                    location, raw = child
                    add(
                        location if location else parent,
                        raw, path, match.start(),
                    )
                    if parent and raw and "*" not in raw:
                        parent = join_location(parent, raw)

    # 5. getDir / external dirs: the directory itself is a store.
    for match in re.finditer(r"\bgetDir\s*\(", text):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if args:
            value = sources.resolve_expr(path, args[0])
            if value and "*" not in value:
                add("appData", "app_" + value, path, match.start())
    for func, location in (
        ("getExternalFilesDir", "externalFiles"),
        ("getExternalCacheDir", "externalCache"),
        ("getExternalMediaDirs", "externalMedia"),
    ):
        for match in re.finditer(r"\b" + func + r"\s*\(", text):
            end = balanced(text, match.end() - 1)
            args = split_args(text[match.end():end - 1])
            if args and args[0] != "null":
                value = sources.resolve_expr(path, args[0])
                if value and "*" not in value:
                    add(location, value, path, match.start())

    # 6. SharedPreferences names.
    for match in re.finditer(
        r"\b(?:getSharedPreferences|deleteSharedPreferences)"
        r"\s*\(",
        text,
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if args:
            value = sources.resolve_expr(path, args[0])
            if value and "*" not in value:
                add("shared_prefs", value, path, match.start())

    # 7. Database names.
    for match in re.finditer(
        r"\b(?:getDatabasePath|openOrCreateDatabase|"
        r"deleteDatabase)\s*\(",
        text,
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if args:
            value = sources.resolve_expr(path, args[0])
            if value and "*" not in value:
                add("databases", value, path, match.start())
    for match in re.finditer(r"\bSQLiteOpenHelper\s*\(", text):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if len(args) >= 2:
            value = sources.resolve_expr(path, args[1])
            if value and "*" not in value:
                add("databases", value, path, match.start())

    # 8. Android Keystore aliases.
    for pattern in (
        r"\bKeyGenParameterSpec\.Builder\s*\(",
        r"\.(?:getKey|containsAlias|deleteEntry|setKeyAlias)"
        r"\s*\(",
    ):
        for match in re.finditer(pattern, text):
            end = balanced(text, match.end() - 1)
            args = split_args(text[match.end():end - 1])
            if args:
                value = sources.resolve_expr(path, args[0])
                if value and "*" not in value:
                    add("keystore", value, path, match.start())


def child_path(sources, path, expr):
    """(location|None, raw path) for a child expression.

    A leading ``$configurationDirectoryName/`` (or a resolved
    ``Frecency/`` / ``Dikciz/`` under an unknown parent) pins
    the config tree. Other dynamic segments stay as ``*`` for
    normalize_store to truncate.
    """
    expr = expr.strip()
    template = re.match(
        r'"\$configurationDirectoryName/(.*)"$', expr, re.DOTALL
    )
    if template:
        rest = sources._expand_template(path, template.group(1))
        return ("configTree", rest if rest is not None else "*")
    value = sources.resolve_expr(path, expr)
    if value is None:
        # Wholly dynamic: a static literal prefix in a
        # concatenation still names a directory ("rollback/" + id).
        concat = re.match(r'"([^"$]+)"\s*\+', expr)
        if concat:
            return (None, concat.group(1) + "*")
        return None
    return (None, value)


def location_matches(found_location, row_location):
    """A located sighting covers its row or a row under it."""
    if found_location is None:
        return True
    if row_location is None:
        return False
    # A relative sighting (control/x from a bare literal) pins
    # the tail of the location; a located sighting covers rows
    # at or under it.
    return row_location == found_location or \
        row_location.startswith(found_location + "/") or \
        row_location.endswith("/" + found_location)


def check(registry, found):
    """Problem list for a registry dict and collected stores."""
    stores = registry.get("stores", [])
    not_stores = registry.get("notStores", [])
    problems = []

    registered = {}
    for entry in stores:
        key = (entry.get("location"), entry.get("name"))
        if key in registered:
            problems.append(
                f"duplicate registry entry: {key[0]}/{key[1]}"
            )
        if not entry.get("location") or not entry.get("name"):
            problems.append(
                f"registry entry needs location and name: {entry!r}"
            )
        if "/" in (entry.get("name") or ""):
            problems.append(
                f"{key[0]}/{key[1]}: name must be one segment; "
                "put directories in location"
            )
        registered[key] = entry
        fate = entry.get("class")
        if fate not in CLASSES:
            problems.append(
                f"{key[0]}/{key[1]}: unknown fate class {fate!r}"
            )
        if fate == "NAME" and entry.get("id") not in MANIFEST_IDS:
            problems.append(
                f"{key[0]}/{key[1]}: NAME store needs a fixed "
                f"manifest id, got {entry.get('id')!r}"
            )
        if fate != "NAME" and "id" in entry:
            problems.append(
                f"{key[0]}/{key[1]}: only NAME stores carry an id"
            )
    not_store_keys = set()
    for entry in not_stores:
        key = (entry.get("location"), entry.get("name"))
        if key in registered or key in not_store_keys:
            problems.append(
                f"{key[0]}/{key[1]}: in both stores and notStores"
                if key in registered else
                f"duplicate notStores entry: {key[0]}/{key[1]}"
            )
        if not entry.get("reason"):
            problems.append(
                f"{key[0]}/{key[1]}: notStores entry needs a reason"
            )
        not_store_keys.add(key)

    def covered(location, name):
        for key in list(registered) + list(not_store_keys):
            if key[1] == name and location_matches(location, key[0]):
                return True
        return False

    for (location, name), (path, line) in sorted(
        found.items(), key=lambda item: (item[0][1], item[0][0] or "")
    ):
        if not covered(location, name):
            try:
                relative = path.relative_to(ROOT)
            except ValueError:
                relative = path
            where = f"{location}/{name}" if location else name
            problems.append(
                f"{relative}:{line}: store {where!r} has no fate "
                "in the registry"
            )

    # Stale rows: a located sighting covers rows at/under it;
    # a name-only sighting covers a row only when it is the
    # sole row with that name, so same-name distinct stores
    # each need located evidence.
    name_counts = {}
    for _, name in registered:
        name_counts[name] = name_counts.get(name, 0) + 1
    for (location, name), entry in sorted(registered.items()):
        if entry.get("future") or entry.get("legacy"):
            continue
        alive = False
        for found_location, found_name in found:
            if found_name != name:
                continue
            if found_location is None:
                if name_counts[name] == 1:
                    alive = True
            elif location_matches(found_location, location):
                alive = True
        if not alive:
            problems.append(
                f"{location}/{name}: registered but not found "
                "in sources (stale entry, or mark future: true)"
            )
    return problems


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sources", type=Path, default=SOURCES)
    parser.add_argument("--registry", type=Path, default=REGISTRY)
    args = parser.parse_args(argv)
    registry = json.loads(args.registry.read_text(encoding="utf-8"))
    found = collect(args.sources)
    problems = check(registry, found)
    if problems:
        print("private-store fate check FAILED:")
        for problem in problems:
            print(f"  {problem}")
        return 1
    print(
        f"private-store fates OK: {len(found)} located/named "
        f"store sightings in sources, "
        f"{len(registry.get('stores', []))} fates registered, "
        f"{len(registry.get('notStores', []))} not-stores"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
