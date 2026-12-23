"""Private-store fate checker: idiom coverage and registry keying.

Each synthetic source uses an idiom a new store could hide
behind; the checker must collect it at the right location so
an unregistered store fails the gate instead of slipping into
(or out of) a backup silently.
"""

import importlib.util
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/check-private-store-fates.py"
spec = importlib.util.spec_from_file_location(
    "check_private_store_fates", SCRIPT
)
checker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checker)


def collect(tmp_path, files):
    for name, text in files.items():
        (tmp_path / name).write_text(text)
    return set(checker.collect(tmp_path))


def test_multiline_file_and_constants(tmp_path):
    found = collect(tmp_path, {
        "A.kt": """
            object A {
                private const val FILE_NAME =
                    "multiline.json"
                fun f(context: Context) = File(
                    context.filesDir,
                    FILE_NAME,
                )
            }
        """,
    })
    assert ("filesDir", "multiline.json") in found


def test_cross_file_constant_template_and_concat(tmp_path):
    found = collect(tmp_path, {
        "Names.kt": """
            object Names {
                const val CONTROL = "control"
                const val STORE = "cross.json"
            }
        """,
        "Use.kt": """
            fun f(context: Context) {
                File(context.filesDir, "${Names.CONTROL}/${Names.STORE}")
                File(context.filesDir, "control/" + Names.STORE)
                File(context.filesDir, Names.CONTROL + "/" +
                    "concat.json")
            }
        """,
    })
    assert ("filesDir/control", "cross.json") in found
    assert ("filesDir/control", "concat.json") in found


def test_getdir_cache_resolve_and_external(tmp_path):
    found = collect(tmp_path, {
        "A.kt": """
            fun f(context: Context) {
                context.getDir("vault", Context.MODE_PRIVATE)
                File(context.cacheDir, "thumb-cache")
                context.filesDir.resolve("resolved.json")
                context.cacheDir.resolveSibling("sibling.json")
                context.getExternalFilesDir("exports")
                File(context.noBackupFilesDir, "nobackup.json")
            }
        """,
    })
    assert ("appData", "app_vault") in found
    assert ("cacheDir", "thumb-cache") in found
    assert ("filesDir", "resolved.json") in found
    assert ("cacheDir", "sibling.json") in found
    assert ("externalFiles", "exports") in found
    assert ("noBackupFilesDir", "nobackup.json") in found


def test_preferences_database_and_keystore_multiline(tmp_path):
    found = collect(tmp_path, {
        "A.kt": """
            private const val PREFS = "my_prefs"
            private const val ALIAS = "my-wrap-key"
            class Store(context: Context) : SQLiteOpenHelper(
                context,
                "my.db",
                null,
                1,
            )
            fun f(context: Context, keyStore: KeyStore) {
                context.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE,
                )
                context.getDatabasePath("other.sqlite")
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT,
                )
                keyStore.containsAlias("legacy-key")
            }
        """,
    })
    assert ("shared_prefs", "my_prefs") in found
    assert ("databases", "my.db") in found
    assert ("databases", "other.sqlite") in found
    assert ("keystore", "my-wrap-key") in found
    assert ("keystore", "legacy-key") in found


def test_variable_location_and_path_spelling_dedupe(tmp_path):
    found = collect(tmp_path, {
        "A.kt": """
            fun f(context: Context) {
                val control = File(context.filesDir, "control")
                File(control, "keys.json")
                File(context.filesDir, "control/keys.json")
            }
        """,
    })
    located = {key for key in found if key[1] == "keys.json"
               and key[0] is not None}
    assert located == {("filesDir/control", "keys.json")}


def registry(*stores):
    return {"stores": list(stores), "notStores": []}


def row(location, name, fate="OUT", **extra):
    return {"location": location, "name": name,
            "class": fate, **extra}


def test_same_name_distinct_locations(tmp_path):
    found = collect(tmp_path, {
        "A.kt": """
            fun f(context: Context, root: File) {
                File(context.filesDir, "logs")
                File(root, "logs")
            }
        """,
    })
    # Only the filesDir sighting is located; a configTree/logs
    # row cannot ride on it.
    problems = checker.check(
        registry(row("filesDir", "logs"),
                 row("configTree", "logs")),
        {(loc, name): (tmp_path / "A.kt", 1)
         for loc, name in found},
    )
    assert any("configTree/logs" in p for p in problems)
    assert not any("filesDir/logs" in p for p in problems)


def test_unregistered_located_store_fails(tmp_path):
    problems = checker.check(
        registry(row("filesDir", "known.json")),
        {("filesDir/control", "known.json"):
         (tmp_path / "A.kt", 3)},
    )
    assert any("filesDir/control/known.json" in p
               for p in problems)


def test_duplicate_and_future_rows(tmp_path):
    problems = checker.check(
        registry(
            row("filesDir", "a.json"),
            row("filesDir", "a.json"),
            row("filesDir", "later.json", future=True),
            row("keystore", "wrap", fate="NAME"),
        ),
        {("filesDir", "a.json"): (tmp_path / "A.kt", 1)},
    )
    assert any("duplicate" in p for p in problems)
    assert not any("later.json" in p for p in problems)
    assert any("manifest id" in p for p in problems)


def test_real_registry_is_location_keyed_and_deduped():
    data = json.loads(
        (ROOT / "app/src/testDikcizDebug/resources"
         / "private-store-fates-v1.json").read_text()
    )
    keys = [(e["location"], e["name"]) for e in data["stores"]]
    assert len(keys) == len(set(keys))
    assert all("/" not in name for _, name in keys)
    # Distinct same-name stores stay distinct rows.
    assert ("filesDir", "logs") in keys
    assert ("configTree", "logs") in keys
    assert ("filesDir/control", "remote-auth.json") in keys
    assert ("configTree/control", "remote-auth.json") in keys
    # Keystore and query-memory fates are recorded.
    assert any(loc == "keystore" for loc, _ in keys)
    assert any("query-memory" in name for _, name in keys)
