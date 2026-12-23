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
            row("filesDir", "later.json", future=True,
                note="later", reviewBy="2999-01-01"),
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


# -- Delta review: idioms, exact evidence, staleness ----------

def test_openfile_datastore_room_encrypted_default(tmp_path):
    found = collect(tmp_path, {
        "A.kt": """
            fun f(context: Context) {
                context.openFileOutput("opened.json", 0)
                context.openFileInput("read.json")
                context.deleteFile("gone.json")
                val prefs = context.preferencesDataStore(
                    name = "settings"
                )
                val proto = context.dataStore(
                    fileName = "proto.pb",
                    serializer = ProtoSerializer,
                )
                val db = Room.databaseBuilder(
                    context, AppDb::class.java, "room.db"
                ).build()
                val db2 = Room.databaseBuilder<AppDb>(
                    context, "room2.db"
                ).build()
                EncryptedSharedPreferences.create(
                    context, "secret_prefs", masterKey,
                    EncryptedSharedPreferences
                        .PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences
                        .PrefValueEncryptionScheme.AES256_GCM,
                )
                EncryptedSharedPreferences.create(
                    "legacy_secret", "alias", context,
                    EncryptedSharedPreferences
                        .PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences
                        .PrefValueEncryptionScheme.AES256_GCM,
                )
                PreferenceManager
                    .getDefaultSharedPreferences(context)
            }
        """,
    })
    assert ("filesDir", "opened.json") in found
    assert ("filesDir", "read.json") in found
    assert ("filesDir", "gone.json") in found
    assert ("filesDir/datastore",
            "settings.preferences_pb") in found
    assert ("filesDir/datastore", "proto.pb") in found
    assert ("databases", "room.db") in found
    assert ("databases", "room2.db") in found
    assert ("shared_prefs", "secret_prefs") in found
    assert ("shared_prefs", "legacy_secret") in found
    assert ("shared_prefs", "default_preferences") in found


def test_absolute_template_plus_raw_escaped_getter(tmp_path):
    found = collect(tmp_path, {
        "A.kt": r'''
            object A {
                val getterName get() = "getter.json"
                val blockGetter: String
                    get() { return "block.json" }
                fun functionName() = "function.json"
                fun blockFunction(): String {
                    return "blockfn.json"
                }
                fun f(context: Context, dir: File) {
                    File("/sdcard/Frecency/abs-shared.json")
                    File("/storage/emulated/0/Dikciz/legacy.json")
                    File(
                        "/data/data/eu.psyb0t.dikciz.launcher" +
                            "/files/abs-private.json"
                    )
                    File(
                        "/data/user/10/eu.psyb0t.dikciz" +
                            ".launcher.debug/shared_prefs/" +
                            "abs_prefs.xml"
                    )
                    File("/data/local/tmp/unknown.json")
                    File("${context.filesDir}/templated.json")
                    File("${dir}/control/dynamic-root.json")
                    File(context.filesDir.path + "/plus.json")
                    File(dir.path + "/control/plus-tail.json")
                    File(context.filesDir, "raw.json")
                    File(context.filesDir, """triple.json""")
                    File(context.filesDir, "escaped\u002ejson")
                    File(context.filesDir, getterName)
                    File(context.filesDir, blockGetter)
                    File(context.filesDir, functionName())
                    File(context.filesDir, blockFunction())
                    File(context.filesDir, "concat" + ".json")
                }
            }
        ''',
    })
    assert ("configTree", "abs-shared.json") in found
    assert ("configTree", "legacy.json") in found
    assert ("filesDir", "abs-private.json") in found
    assert ("shared_prefs", "abs_prefs") in found
    assert ("absolute/data/local/tmp", "unknown.json") in found
    assert ("filesDir", "templated.json") in found
    assert ("control", "dynamic-root.json") in found
    assert ("filesDir", "plus.json") in found
    assert ("control", "plus-tail.json") in found
    assert ("filesDir", "triple.json") in found
    assert ("filesDir", "escaped.json") in found
    assert ("filesDir", "getter.json") in found
    assert ("filesDir", "block.json") in found
    assert ("filesDir", "function.json") in found
    assert ("filesDir", "blockfn.json") in found
    assert ("filesDir", "concat.json") in found


def test_keystore_entry_and_masterkey(tmp_path):
    found = collect(tmp_path, {
        "A.kt": """
            fun f(context: Context, keyStore: KeyStore) {
                keyStore.getEntry("entry-key", null)
                keyStore.setKeyEntry("set-key", key, null, null)
                keyStore.setCertificateEntry("cert-key", cert)
                keyStore.getCertificate("read-cert")
                keyStore.isKeyEntry("check-key")
                MasterKey.Builder(context, "master-alias")
                MasterKey.Builder(context)
                MasterKeys.getOrCreate("legacy-master")
            }
        """,
    })
    for alias in (
        "entry-key", "set-key", "cert-key", "read-cert",
        "check-key", "master-alias", "legacy-master",
        "_androidx_security_master_key_",
    ):
        assert ("keystore", alias) in found


def test_exact_location_evidence(tmp_path):
    # A sighting at filesDir/x does not cover or keep alive
    # filesDir/control/x, and the reverse does not either.
    problems = checker.check(
        registry(row("filesDir/control", "x.json")),
        {("filesDir", "x.json"): (tmp_path / "A.kt", 1)},
    )
    assert any("filesDir/x.json" in p for p in problems)
    assert any("filesDir/control/x.json" in p for p in problems)
    problems = checker.check(
        registry(row("filesDir", "x.json")),
        {("filesDir/control", "x.json"):
         (tmp_path / "A.kt", 1)},
    )
    assert any("filesDir/control/x.json" in p for p in problems)
    assert any("filesDir/x.json" in p for p in problems)
    # Relative tail matching two rows is ambiguous evidence.
    problems = checker.check(
        registry(
            row("filesDir/control", "x.json"),
            row("configTree/control", "x.json"),
        ),
        {("control", "x.json"): (tmp_path / "A.kt", 1)},
    )
    assert any("multiple" in p for p in problems)
    # Unique relative tail is exact enough.
    problems = checker.check(
        registry(row("filesDir/control", "x.json")),
        {("control", "x.json"): (tmp_path / "A.kt", 1)},
    )
    assert problems == []


def test_duplicate_manifest_ids(tmp_path):
    problems = checker.check(
        registry(
            row("filesDir", "a.json", fate="NAME", id="bridges"),
            row("configTree", "b.json", fate="NAME",
                id="bridges"),
        ),
        {
            ("filesDir", "a.json"): (tmp_path / "A.kt", 1),
            ("configTree", "b.json"): (tmp_path / "A.kt", 2),
        },
    )
    assert any("duplicate manifest id" in p for p in problems)


def test_future_legacy_staleness(tmp_path):
    import datetime
    today = datetime.date(2026, 12, 24)
    found = {("filesDir", "a.json"): (tmp_path / "A.kt", 1)}
    # Future row that arrived, expired review, missing
    # reviewBy/note, and future+legacy all fail.
    problems = checker.check(
        registry(row(
            "filesDir", "a.json", future=True,
            note="arrives later", reviewBy="2027-06-30",
        )),
        found, today=today,
    )
    assert any("marked future but found" in p for p in problems)
    problems = checker.check(
        registry(row(
            "filesDir", "later.json", future=True,
            note="arrives later", reviewBy="2026-01-01",
        )),
        {}, today=today,
    )
    assert any("has passed" in p for p in problems)
    problems = checker.check(
        registry(row("filesDir", "later.json", future=True)),
        {}, today=today,
    )
    assert any("reviewBy" in p for p in problems)
    assert any("needs a note" in p for p in problems)
    problems = checker.check(
        registry(row(
            "filesDir", "later.json", future=True, legacy=True,
            note="both", reviewBy="2027-06-30",
        )),
        {}, today=today,
    )
    assert any("mutually exclusive" in p for p in problems)
    # Legacy with evidence and a live review date is fine;
    # future without evidence and a live date is fine.
    problems = checker.check(
        registry(
            row("filesDir", "a.json", legacy=True,
                note="preserved", reviewBy="2027-06-30"),
            row("filesDir", "later.json", future=True,
                note="arrives later", reviewBy="2027-06-30"),
        ),
        found, today=today,
    )
    assert problems == []


def test_located_unnormalizable_names_fail_closed(tmp_path):
    # Space / plus / backslash / .. in a located name used to
    # normalize to None and vanish: an unregistered store
    # slipped past. Located sightings now collect exactly
    # (space/plus/backslash) or under unnormalizable/ (..),
    # so check() fails until a fate is registered -- and a
    # traversal can never be registered away.
    found = collect(tmp_path, {
        "A.kt": r'''
            fun f(context: Context, dir: File) {
                File(context.filesDir, "my store.json")
                File(context.filesDir, "a+b.json")
                File(context.filesDir, "a\\b.json")
                File(context.filesDir, "../evil.json")
                File(context.filesDir, "control/../../evil2.json")
                File(context.filesDir, "..")
                context.getSharedPreferences(
                    "my prefs", Context.MODE_PRIVATE
                )
                context.openFileOutput("plus+name", 0)
                File(context.filesDir, """raw store.json""")
                File(context.filesDir, """raw+plus.json""")
                File(context.filesDir, """raw\backslash.json""")
                File("/sdcard/Frecency/abs store.json")
                File("${dir}/dynamic store.json")
                File("${dir}/../dynamic-evil.json")
                val up = File(context.filesDir, "../shared_prefs")
                File(up, "escaped.json")
                val note = "hello world.json"
            }
        ''',
    })
    assert ("filesDir", "my store.json") in found
    assert ("filesDir", "a+b.json") in found
    assert ("filesDir", "a\\b.json") in found
    assert ("shared_prefs", "my prefs") in found
    assert ("filesDir", "plus+name") in found
    assert ("filesDir", "raw store.json") in found
    assert ("filesDir", "raw+plus.json") in found
    assert ("filesDir", "raw\\backslash.json") in found
    assert ("configTree", "abs store.json") in found
    assert (None, "dynamic store.json") in found
    unnormalizable = {
        name for location, name in found
        if location == "unnormalizable"
    }
    assert "filesDir/../evil.json" in unnormalizable
    assert "filesDir/control/../../evil2.json" in unnormalizable
    assert "filesDir/.." in unnormalizable
    assert "*/../dynamic-evil.json" in unnormalizable
    assert any(
        "escaped.json" in name for name in unnormalizable
    )
    # Unlocated prose is still not a store.
    assert not any(
        name == "hello world.json" for _, name in found
    )
    # Check fails on each; registering the exact space name
    # covers that one, the traversal still fails.
    problems = checker.check(
        registry(row("filesDir", "my store.json")),
        {key: (tmp_path / "A.kt", 1) for key in found},
    )
    assert not any("my store.json" in p for p in problems)
    assert any("a+b.json" in p for p in problems)
    assert any("unnormalizable" in p for p in problems)
    assert any("evil.json" in p for p in problems)
