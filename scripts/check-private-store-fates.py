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
``filesDir``) is one row, not two. Evidence is exact: a located
sighting covers only the row at that exact location (a sighting
at ``filesDir/x`` does not keep ``filesDir/control/x`` alive,
nor the reverse); a relative sighting (``control/x`` under an
unknown root) covers a row only when exactly one row matches
that tail, so an ambiguous tail forces a located sighting in
code; a name-only sighting (a bare ``.json`` literal) matches
any row with that name for coverage, but keeps a row alive
only when it is the sole row with that name. NAME manifest IDs
must be unique. ``future``/``legacy`` rows must carry a note
and a ``reviewBy`` date that has not passed, and a future row
that now appears in sources fails until the flag is removed:
neither flag is a permanent stale-row exemption.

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
    names (literal or constant, multiline),
    ``EncryptedSharedPreferences.create`` names and
    ``getDefaultSharedPreferences`` (the package-prefixed
    default file, registered as ``default_preferences``);
  * ``openFileInput`` / ``openFileOutput`` / ``deleteFile``
    names (``filesDir`` stores);
  * DataStore delegates (``preferencesDataStore(name=...)``
    -> ``filesDir/datastore/<name>.preferences_pb``,
    ``dataStore(fileName=...)`` -> ``filesDir/datastore/``);
  * database names (``SQLiteOpenHelper`` constructor,
    ``getDatabasePath``, ``openOrCreateDatabase``,
    ``deleteDatabase``, ``Room.databaseBuilder``);
  * Android Keystore aliases (``KeyGenParameterSpec.Builder``,
    ``getKey`` / ``containsAlias`` / ``deleteEntry`` /
    ``setKeyAlias`` / ``getEntry`` / ``setEntry`` /
    ``setKeyEntry`` / ``setCertificateEntry`` /
    ``getCertificate`` arguments, ``MasterKey.Builder`` /
    ``MasterKeys.getOrCreate``);
  * absolute paths (``/sdcard/Frecency/...`` and
    ``/data/data/<pkg>/files/...`` spellings map to their
    logical locations; an unknown absolute path collects
    under ``absolute/...`` and fails until registered);
  * templates and ``+`` concatenation over a dynamic root
    (``"${dir}/x.json"``, ``filesDir.path + "/x.json"``),
    raw triple-quoted strings, escaped literals
    (``"x\u002ejson"``), and getter/function-returned names
    (``val x get() = "x.json"``, ``fun name() = "x.json"``);
  * ``*_DIRECTORY*`` / ``*_DIR`` / ``*_FILE*`` / ``*_MARKER`` /
    ``*PREFERENCES`` string constants.

A located sighting whose name cannot be normalized into the
usual path charset -- a space, a plus, a backslash, a ``..``
traversal segment -- fails closed instead of being dropped:
space/plus/backslash names collect at their exact location
(and fail until registered with a fate), and a ``..`` segment
collects under ``unnormalizable/`` where no registry row can
cover it. Only an unlocated bare literal keeps the old
path-charset filter, so prose mentioning a file is not a store.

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
import datetime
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
    r"(?::\s*String\s*)?"
    r"(?:get\s*\(\s*\)\s*(?::\s*String\s*)?"
    r"(?:=|\{\s*return\s+)|=\s*)"
)
# fun name(...) = "x.json" / fun name(): String { return ... }
FUNCTION_DECL = re.compile(
    r"\bfun\s+(?:<[^>]*>\s*)?(" + IDENT + r")\s*\("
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
        if token.startswith('"""'):
            inner = token[3:-3] if token.endswith('"""') else ""
            # A raw string that is exactly a path/template is
            # a store name ("""x.json"""); SQL/JS payloads are
            # not. Keep it as a normal literal, offset-padded.
            if inner and "\n" not in inner and len(inner) <= 200 \
                    and re.fullmatch(
                        r"[A-Za-z0-9_.\-/+\\ ${}]+", inner
                    ):
                # Raw backslashes are literal; escape them so
                # the normal-literal form means the same name.
                kept = '"' + inner.replace(
                    "\\", "\\\\"
                ) + '"'
                return kept + " " * max(
                    0, len(token) - len(kept)
                )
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


_ESCAPES = {
    "n": "\n", "t": "\t", "r": "\r", "b": "\b",
    '"': '"', "'": "'", "\\": "\\", "/": "/",
}


def unescape_literal(literal):
    """Kotlin string escapes; \\$ stays a sentinel, not a ref."""
    if "\\" not in literal:
        return literal
    out = []
    i = 0
    while i < len(literal):
        char = literal[i]
        if char == "\\" and i + 1 < len(literal):
            nxt = literal[i + 1]
            if nxt == "$":
                out.append("\x00")
                i += 2
                continue
            if nxt == "u" and i + 5 < len(literal) + 1 \
                    and len(literal) >= i + 6:
                try:
                    out.append(
                        chr(int(literal[i + 2:i + 6], 16))
                    )
                    i += 6
                    continue
                except ValueError:
                    pass
            out.append(_ESCAPES.get(nxt, nxt))
            i += 2
            continue
        out.append(char)
        i += 1
    return "".join(out)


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
        # Function-returned names: fun name() = "x.json".
        for path, text in self.files.items():
            for match in FUNCTION_DECL.finditer(text):
                name = match.group(1)
                if (path, name) in self.decls:
                    continue
                end = balanced(text, match.end() - 1)
                rest = text[end:end + 200]
                ret = re.match(
                    r"\s*(?::\s*[\w<>?,. ]+?)?"
                    r"(?:=|\{\s*return)\s*",
                    rest,
                )
                if not ret:
                    continue
                expr = self._initializer(
                    text, end + ret.end(),
                )
                # Only string-returning functions name stores;
                # a fun file() = ... returning a File must not
                # pollute constant resolution for "file".
                if expr is None or not (
                    expr.startswith('"')
                    or re.match(
                        r"[A-Z][A-Z0-9_]*(\s*\+|$)", expr
                    )
                ):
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
        # Block getter/function return: "x.json" }
        expr = expr.rstrip().rstrip("};").rstrip()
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
        elif name == name.upper() and any(
            char.isalpha() for char in name
        ) or (qualifier and qualifier[:1].isupper()):
            # Cross-file: constants (UPPER_CASE) and qualified
            # Obj.member only. A lowercase val root/file/name
            # in another file is a different variable, and
            # resolving $root through it invents sightings.
            candidates = sorted(self.decl_files.get(name, ()))
        else:
            candidates = []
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
                # Dotted/call chain: filesDir.path,
                # context.filesDir.absolutePath, name(),
                # getFilesDir().path. A chain naming a known
                # location resolves to that location token, so
                # filesDir.path + "/x.json" collects located;
                # a call to a name-returning function resolves
                # through its declaration; anything else is a
                # dynamic "*" root segment.
                chain_end = i + match.end()
                is_call = False
                while True:
                    tail = expr[chain_end:]
                    call = re.match(r"\s*\(", tail)
                    if call:
                        is_call = True
                        chain_end += call.end() - 1
                        chain_end = balanced(expr, chain_end)
                        continue
                    dot = re.match(
                        r"\s*\.\s*(" + IDENT + r")", tail
                    )
                    if dot:
                        chain_end += dot.end()
                        continue
                    break
                chain = expr[i:chain_end]
                if chain_end == i + match.end():
                    value = self.resolve_constant(
                        path, match.group(2), match.group(1)
                    )
                elif is_call and "(" in chain:
                    value = self.resolve_constant(
                        path, match.group(2), match.group(1)
                    )
                    if value is None:
                        value = self._chain_location(path, chain)
                else:
                    value = self._chain_location(path, chain)
                    if value is None:
                        value = self.resolve_constant(
                            path, match.group(2), match.group(1)
                        )
                if value is None:
                    parts.append("*")
                else:
                    parts.append(value)
                    saw_static = True
                i = chain_end
            expect_operand = False
        if expect_operand or not saw_static:
            return None
        return "".join(parts)

    def _chain_location(self, path, chain):
        """Location token a path-valued chain denotes, or None.

        ``context.filesDir``, ``filesDir.path`` and a located
        variable are path-valued; ``file.name`` is a basename
        and ``root.canonicalFile`` a File, neither is a
        location string.
        """
        segments = re.findall(IDENT, chain)
        if not segments:
            return None
        path_props = {
            "path", "absolutePath", "canonicalPath",
            "parent", "parentFile",
        }
        getters = {
            "getFilesDir": "filesDir",
            "getCacheDir": "cacheDir",
            "getCodeCacheDir": "codeCacheDir",
            "getNoBackupFilesDir": "noBackupFilesDir",
            "getDataDir": "appData",
        }
        for segment in segments:
            if segment in getters and (
                segments[-1] == segment
                or segments[-1] in path_props
            ):
                return getters[segment]
        best = None
        best_at = -1
        for token, location in LOCATION_TOKENS:
            if token in segments and (
                segments[-1] == token
                or segments[-1] in path_props
            ):
                at = len(segments) - 1 - segments[::-1].index(
                    token
                )
                if at > best_at:
                    best_at = at
                    best = location
        if best:
            return best
        if len(segments) == 1 or segments[-1] in path_props:
            return self.var_locations.get(
                (path, segments[0])
            )
        return None

    def _expand_template(self, path, literal):
        """Expand $CONST refs; dynamic parts become "*".

        ``${context.filesDir}/x.json`` expands to the location
        token; ``${dir}/x.json`` to ``*/x.json`` (normalize
        keeps the static tail); an escaped ``\\$`` is a
        literal dollar, never a reference.
        """
        literal = unescape_literal(literal)
        if "$" not in literal:
            return literal.replace("\x00", "$")
        out = []
        i = 0
        while i < len(literal):
            if literal[i] != "$":
                nxt = literal.find("$", i)
                if nxt < 0:
                    nxt = len(literal)
                out.append(literal[i:nxt])
                i = nxt
                continue
            braced = re.match(r"\$\{([^}]*)\}", literal[i:])
            if braced:
                inner = braced.group(1).strip()
                value = None
                ref = re.fullmatch(
                    r"(?:(" + IDENT + r")\.)?(" + IDENT + r")",
                    inner,
                )
                if ref:
                    value = self.resolve_constant(
                        path, ref.group(2), ref.group(1)
                    )
                if value is None:
                    value = self._chain_location(path, inner)
                out.append(value if value is not None else "*")
                i += braced.end()
                continue
            # Unbraced $ident only: $NAME.xml is NAME + ".xml",
            # never a qualified reference.
            ref = re.match(
                r"\$(" + IDENT + r")",
                literal[i:],
            )
            if not ref:
                out.append("$")
                i += 1
                continue
            value = self.resolve_constant(path, ref.group(1))
            if value is None:
                value = self.var_locations.get(
                    (path, ref.group(1))
                )
            out.append(value if value is not None else "*")
            i += ref.end()
        return "".join(out).replace("\x00", "$")

    # -- location inference -------------------------------------

    def _infer_var_locations(self):
        """Map variables to locations from their assignments.

        ``val control = File(filesDir, "control")`` makes
        ``control`` mean filesDir/control in that file, so a
        later ``File(control, "audit-keys.json")`` is located.
        Iterates to a fixed point for chained assignments.
        """
        pattern = re.compile(
            r"\bval\s+(" + IDENT + r")\s*"
            r"(?:(?::[^=\n]+)?\s*"
            r"(?:get\s*\(\s*\)\s*(?::[^=\n]+)?)?=\s*"
            r"|get\s*\(\s*\)\s*\{\s*return\s+)"
        )
        # A name also used as a parameter/lambda argument in
        # the file shadows the val in some scopes; located
        # evidence through it would be inexact, so drop it.
        param_names = {}
        for path, text in self.files.items():
            names = set(re.findall(
                r"\{\s*(" + IDENT + r")\s*->", text
            ))
            names.update(re.findall(
                r"[(,]\s*(" + IDENT + r")\s*:", text
            ))
            param_names[path] = names
        ambiguous = set()
        for _ in range(4):
            changed = False
            for path, text in self.files.items():
                for match in pattern.finditer(text):
                    name = match.group(1)
                    if name in param_names.get(path, ()):
                        continue
                    if (path, name) in ambiguous:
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
                        existing = self.var_locations.get(
                            (path, name)
                        )
                        if existing and existing != location:
                            # Same name, different directories
                            # in one file: located evidence
                            # through it would be inexact.
                            del self.var_locations[(path, name)]
                            ambiguous.add((path, name))
                            changed = True
                        elif not existing:
                            self.var_locations[
                                (path, name)
                            ] = location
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
            if parent:
                # Dynamic intermediate segment: the nested
                # location is parent/<dynamic>, not parent.
                return parent + "/*"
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


_APPDATA_SUBDIRS = {
    "files": "filesDir",
    "cache": "cacheDir",
    "code_cache": "codeCacheDir",
    "no_backup": "noBackupFilesDir",
    "shared_prefs": "shared_prefs",
    "databases": "databases",
}


def canonical_location(location):
    """appData/shared_prefs is shared_prefs, and so on."""
    if not location:
        return location
    parts = location.split("/")
    if parts[0] == "appData" and len(parts) >= 2 \
            and parts[1] in _APPDATA_SUBDIRS:
        return "/".join(
            [_APPDATA_SUBDIRS[parts[1]]] + parts[2:]
        )
    return location


# Own package IDs (dikciz flavor + debug suffix + upstream).
_OWN_PACKAGES = {
    "eu.psyb0t.dikciz.launcher",
    "eu.psyb0t.dikciz.launcher.debug",
    "org.fossify.home",
}
# System trees are read, never private stores.
_SYSTEM_ROOTS = {
    "proc", "sys", "dev", "system", "vendor", "apex",
    "odm", "product", "etc", "usr", "bin", "sbin",
}


def absolute_store(raw):
    """(location, raw) for an absolute path, or None.

    Own private spellings map to logical locations
    (``/sdcard/Frecency/x`` -> configTree, ``/data/data/<own
    pkg>/files/x`` -> filesDir, user/user_de variants
    likewise, case-insensitive tree names canonicalised).
    Other apps' data, shared-storage exports outside the
    config tree and system trees are not private stores and
    collect nothing. Any other absolute path collects under
    ``absolute/...`` so it fails until registered instead of
    slipping past.
    """
    segments = [seg for seg in raw.split("/") if seg]
    if not segments or segments[0] in _SYSTEM_ROOTS:
        return None
    shared_roots = (
        ["sdcard"], ["mnt", "sdcard"],
        ["storage", "emulated", "0"],
        ["storage", "self", "primary"],
    )
    for root in shared_roots:
        if segments[:len(root)] == root:
            rest = segments[len(root):]
            if rest and rest[0].lower() in (
                "frecency", "dikciz",
            ):
                canonical = (
                    "Frecency"
                    if rest[0].lower() == "frecency"
                    else "Dikciz"
                )
                if len(rest) == 1:
                    return ("sharedRoot", canonical)
                return ("configTree", "/".join(rest[1:]))
            return None
    # /data/data/<pkg>/..., /data/user/<n>/<pkg>/...,
    # /data/user_de/<n>/<pkg>/...
    rest = None
    package = None
    if segments[:2] == ["data", "data"] and len(segments) >= 3:
        package, rest = segments[2], segments[3:]
    elif segments[:2] in (["data", "user"], ["data", "user_de"]) \
            and len(segments) >= 4:
        package, rest = segments[3], segments[4:]
    if rest is not None:
        if package not in _OWN_PACKAGES:
            return None
        if not rest:
            return ("appData", "appData")
        if rest[0] in _APPDATA_SUBDIRS:
            if len(rest) == 1:
                return ("appData", rest[0])
            return (
                _APPDATA_SUBDIRS[rest[0]], "/".join(rest[1:]),
            )
        return ("appData", "/".join(rest))
    if segments[0] == "data":
        return ("absolute", "/".join(segments))
    return ("absolute", "/".join(segments))


def normalize_store(location, raw):
    """(location, name) for a collected path, or None.

    ``raw`` may be a relative path: leading segments extend the
    location, the last segment is the store name. Atomic-write
    sibling suffixes fold back to their store. A dynamic ``*``
    segment truncates: ``rollback/*`` registers ``rollback``,
    ``*.json`` registers nothing (the holding directory is the
    store); a dynamic root (``*/control/x.json``) keeps the
    static tail as a relative location.

    Fail closed on located names that do not normalize: a
    sighting with a known location (or a dynamic root with a
    static tail) whose name contains a space, a plus, a
    backslash or any other non-path-charset character collects
    at its exact location instead of being dropped, so it
    fails until a fate is registered for that exact name. A
    ``..`` traversal segment (in the name or in the location
    it was reached through) escapes the located root, so it
    collects under ``unnormalizable/`` where no registry row
    can cover it. An unlocated bare literal keeps the
    path-charset filter: prose is not a store.
    """
    located = location is not None
    if not located:
        raw = raw.strip()
    if not raw:
        return None
    if raw in (".", ".."):
        if located:
            return ("unnormalizable", f"{location}/{raw}")
        return None
    if raw.startswith("/"):
        mapped = absolute_store(raw)
        if mapped is None:
            return None
        location, raw = mapped
        located = True
        if raw in ("Frecency", "Dikciz") \
                and location == "sharedRoot":
            return (location, raw)
    # A dynamic root with a static tail is located enough to
    # fail closed on an unnormalizable tail name.
    dynamic_root = raw.startswith("*/")
    if ".." in raw.split("/") or (
        location and ".." in location.split("/")
    ):
        if located or dynamic_root:
            return (
                "unnormalizable",
                f"{location}/{raw}" if location else raw,
            )
        return None
    if not located and not dynamic_root and not \
            PATH_LIKE.fullmatch(raw.replace("*", "x")):
        return None
    segments = [s for s in raw.split("/") if s not in ("", ".")]
    if not segments:
        if located:
            return ("unnormalizable", f"{location}/{raw}")
        return None
    # Dynamic root: keep the static tail (relative location,
    # exact-unique matching decides coverage).
    if segments[0] == "*":
        segments = segments[1:]
        location = None
        if not segments:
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
    if name in ("Frecency", "Dikciz"):
        # The config-tree root name, wherever it is staged.
        return ("sharedRoot", name)
    if location and "*" in location.split("/"):
        tail = location.split("/*", 1)[-1].strip("/")
        location = tail or None
    if location and kept[:-1]:
        location = join_location(location, "/".join(kept[:-1]))
    elif kept[:-1]:
        # Unlocated path literal: keep the directory segments
        # as a relative location so control/x and x stay
        # distinguishable until a located sighting pins them.
        location = "/".join(kept[:-1])
    if name in (".json", ".db", ".sqlite") \
            and not (located or dynamic_root):
        return None
    return (canonical_location(location), name)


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


def named_arg(sources, path, args, *names):
    """Resolved value of a named argument, or None."""
    for arg in args:
        match = re.match(
            r"(" + "|".join(names) + r")\s*=\s*(.+)$",
            arg, re.DOTALL,
        )
        if match:
            return sources.resolve_expr(path, match.group(2))
    return None


def collect_file(sources, path, text, add):
    # 1. Bare store literals anywhere (templates expanded).
    for match in STRING_LITERAL.finditer(text):
        literal = sources._expand_template(path, match.group(1))
        if literal is None:
            continue
        # A dynamic segment in the file name itself
        # ("namespaces/${id}.json") names no store; a dynamic
        # root ("${dir}/x.json") keeps its static tail.
        if "*" in literal.rsplit("/", 1)[-1]:
            continue
        if literal.startswith("/"):
            # A literal adjacent to + is a concatenation
            # fragment (dir.path + "/control/x.json"), already
            # collected through the whole expression.
            before = text[:match.start()].rstrip()
            after = text[match.end():].lstrip()
            if before.endswith("+") or after.startswith("+"):
                continue
            # A one-segment "/x.json" is a concatenation
            # fragment, not an absolute store. Mapped private/
            # config-tree absolutes collect even without a
            # store suffix (directory stores); unknown
            # absolutes collect only with a store suffix.
            mapped = absolute_store(literal)
            if mapped is not None and (
                mapped[0] != "absolute"
                or literal.endswith(STORE_SUFFIXES)
            ) and len(
                [seg for seg in literal.split("/") if seg]
            ) >= 2:
                add(None, literal, path, match.start())
        elif literal.endswith(STORE_SUFFIXES):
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
                if raw:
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

    # 6. SharedPreferences names, encrypted and default.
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
    for match in re.finditer(
        r"\bEncryptedSharedPreferences\.create\s*\(", text
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        # create(context, name, ...) or create(name, alias, ...)
        for arg in args[:2]:
            value = sources.resolve_expr(path, arg)
            if value and "*" not in value:
                add("shared_prefs", value, path, match.start())
                break
    for match in re.finditer(
        r"\bgetDefaultSharedPreferences\s*\(", text
    ):
        # The file is <package>_preferences.xml; the registry
        # names it default_preferences.
        add(
            "shared_prefs", "default_preferences",
            path, match.start(),
        )

    # 6b. openFileInput/Output/deleteFile: filesDir stores.
    for match in re.finditer(
        r"\b(?:openFileInput|openFileOutput|deleteFile)"
        r"\s*\(",
        text,
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if args:
            value = sources.resolve_expr(path, args[0])
            if value and "*" not in value:
                add("filesDir", value, path, match.start())

    # 6c. DataStore delegates.
    for match in re.finditer(
        r"\bpreferencesDataStore\s*\(", text
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        value = named_arg(sources, path, args, "name")
        if value is None and args:
            value = sources.resolve_expr(path, args[0])
        if value and "*" not in value:
            name = value
            if not name.endswith(".preferences_pb"):
                name += ".preferences_pb"
            add(
                "filesDir/datastore", name, path, match.start()
            )
    for match in re.finditer(r"\bdataStore\s*\(", text):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        value = named_arg(
            sources, path, args, "fileName", "name"
        )
        if value and "*" not in value:
            add(
                "filesDir/datastore", value, path, match.start()
            )

    # 7. Database names, including Room.
    for match in re.finditer(
        r"\b(?:getDatabasePath|openOrCreateDatabase|"
        r"deleteDatabase|openDatabase)\s*\(",
        text,
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if args:
            value = sources.resolve_expr(path, args[0])
            if value and "*" not in value:
                if value.startswith("/"):
                    add(None, value, path, match.start())
                else:
                    add("databases", value, path, match.start())
    for match in re.finditer(r"\bSQLiteOpenHelper\s*\(", text):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        if len(args) >= 2:
            value = sources.resolve_expr(path, args[1])
            if value and "*" not in value:
                add("databases", value, path, match.start())
    for match in re.finditer(
        r"\bRoom\.databaseBuilder\s*(?:<[^>]*>)?\s*\(", text
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        # databaseBuilder(context, Klass::class.java, name) or
        # databaseBuilder<Klass>(context, name)
        for arg in reversed(args):
            value = sources.resolve_expr(path, arg)
            if value and "*" not in value:
                add("databases", value, path, match.start())
                break

    # 8. Android Keystore aliases, including entry accessors
    # and the androidx MasterKey/MasterKeys helpers.
    for pattern in (
        r"\bKeyGenParameterSpec\.Builder\s*\(",
        r"\.(?:getKey|containsAlias|deleteEntry|setKeyAlias|"
        r"getEntry|setEntry|setKeyEntry|setCertificateEntry|"
        r"getCertificate|getCertificateChain|isKeyEntry|"
        r"isCertificateEntry)\s*\(",
    ):
        for match in re.finditer(pattern, text):
            end = balanced(text, match.end() - 1)
            args = split_args(text[match.end():end - 1])
            if args:
                value = sources.resolve_expr(path, args[0])
                if value and "*" not in value:
                    add("keystore", value, path, match.start())
    for match in re.finditer(
        r"\bMasterKey\.Builder\s*\(", text
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        value = None
        if len(args) >= 2:
            value = sources.resolve_expr(path, args[1])
        if not value or "*" in value:
            # Default androidx master key alias.
            value = "_androidx_security_master_key_"
        add("keystore", value, path, match.start())
    for match in re.finditer(
        r"\bMasterKeys\.getOrCreate\s*\(", text
    ):
        end = balanced(text, match.end() - 1)
        args = split_args(text[match.end():end - 1])
        value = None
        if args:
            value = sources.resolve_expr(path, args[0])
        if not value or "*" in value:
            value = "_androidx_security_master_key_"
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


# First segments that make a sighting location exact rather
# than a relative tail.
KNOWN_ROOTS = {
    "filesDir", "noBackupFilesDir", "cacheDir", "codeCacheDir",
    "externalCacheDir", "externalFiles", "externalCache",
    "externalMedia", "appData", "configTree", "sharedRoot",
    "shared_prefs", "databases", "keystore", "absolute",
    "assets",
}


def matched_rows(found_location, name, keys):
    """Registry keys a sighting is exact evidence for.

    Located sighting (known root): only the exact location.
    Relative sighting (``control/x``): rows whose location
    ends with that tail -- returned all, so callers can
    require uniqueness. Name-only: every row with the name.
    """
    same_name = [key for key in keys if key[1] == name]
    if found_location is None:
        return same_name
    if found_location.split("/")[0] in KNOWN_ROOTS:
        return [
            key for key in same_name
            if key[0] == found_location
        ]
    return [
        key for key in same_name
        if key[0] == found_location
        or (key[0] or "").endswith("/" + found_location)
    ]


def _review_problems(entry, key, today):
    """future/legacy rows need a note and a live reviewBy."""
    problems = []
    if entry.get("future") and entry.get("legacy"):
        problems.append(
            f"{key[0]}/{key[1]}: future and legacy are "
            "mutually exclusive"
        )
    if not (entry.get("future") or entry.get("legacy")):
        return problems
    if not entry.get("note") and not entry.get("reason"):
        problems.append(
            f"{key[0]}/{key[1]}: future/legacy row needs a "
            "note saying why"
        )
    review_by = entry.get("reviewBy")
    try:
        review_date = datetime.date.fromisoformat(review_by)
    except (TypeError, ValueError):
        problems.append(
            f"{key[0]}/{key[1]}: future/legacy row needs a "
            f"reviewBy ISO date, got {review_by!r}"
        )
        return problems
    if review_date < today:
        problems.append(
            f"{key[0]}/{key[1]}: future/legacy reviewBy "
            f"{review_by} has passed; re-rule or remove"
        )
    return problems


def check(registry, found, today=None):
    """Problem list for a registry dict and collected stores."""
    if today is None:
        today = datetime.date.today()
    stores = registry.get("stores", [])
    not_stores = registry.get("notStores", [])
    problems = []

    registered = {}
    manifest_ids = {}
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
        if fate == "NAME":
            if entry.get("id") not in MANIFEST_IDS:
                problems.append(
                    f"{key[0]}/{key[1]}: NAME store needs a "
                    f"fixed manifest id, got {entry.get('id')!r}"
                )
            elif entry["id"] in manifest_ids:
                other = manifest_ids[entry["id"]]
                problems.append(
                    f"duplicate manifest id {entry['id']!r}: "
                    f"{other[0]}/{other[1]} and "
                    f"{key[0]}/{key[1]}"
                )
            else:
                manifest_ids[entry["id"]] = key
        if fate != "NAME" and "id" in entry:
            problems.append(
                f"{key[0]}/{key[1]}: only NAME stores carry an id"
            )
        problems.extend(_review_problems(entry, key, today))
    not_store_keys = {}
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
        if "id" in entry:
            problems.append(
                f"{key[0]}/{key[1]}: notStores carry no id"
            )
        problems.extend(_review_problems(entry, key, today))
        not_store_keys[key] = entry

    all_keys = list(registered) + list(not_store_keys)

    def covered(location, name):
        matches = matched_rows(location, name, all_keys)
        if location is None:
            return bool(matches)
        if location.split("/")[0] in KNOWN_ROOTS:
            return bool(matches)
        # Relative tail: exact evidence only when unique.
        return len(matches) == 1

    for (location, name), (path, line) in sorted(
        found.items(), key=lambda item: (item[0][1], item[0][0] or "")
    ):
        if not covered(location, name):
            try:
                relative = path.relative_to(ROOT)
            except ValueError:
                relative = path
            where = f"{location}/{name}" if location else name
            ambiguous = (
                location is not None
                and location.split("/")[0] not in KNOWN_ROOTS
                and len(matched_rows(location, name, all_keys)) > 1
            )
            problems.append(
                f"{relative}:{line}: store {where!r} has no "
                "exact fate in the registry"
                + (
                    " (relative sighting matches multiple "
                    "rows; locate it in code)"
                    if ambiguous else ""
                )
            )

    # Stale rows: exact evidence only. A located sighting
    # keeps alive only its exact row; a relative sighting
    # only a uniquely-matched row; a name-only sighting only
    # the sole row with that name. Future rows with evidence
    # have arrived: the flag itself is stale. Legacy rows
    # may keep evidence (preservation code) but their
    # reviewBy still expires above.
    name_counts = {}
    for _, name in all_keys:
        name_counts[name] = name_counts.get(name, 0) + 1

    def alive(key):
        for found_location, found_name in found:
            if found_name != key[1]:
                continue
            if found_location is None:
                if name_counts[key[1]] == 1:
                    return True
            elif matched_rows(
                found_location, found_name, all_keys
            ) == [key]:
                return True
        return False

    for key, entry in sorted(
        list(registered.items()) + list(not_store_keys.items())
    ):
        location, name = key
        if entry.get("future"):
            if alive(key):
                problems.append(
                    f"{location}/{name}: marked future but "
                    "found in sources; remove future"
                )
            continue
        if entry.get("legacy"):
            continue
        if not alive(key):
            problems.append(
                f"{location}/{name}: registered but not found "
                "in sources (stale entry, or mark future: true "
                "with a reviewBy date)"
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
