#!/usr/bin/env python3
"""Gate the DW-6 category classifier assets.

Enforces the honesty and size contract from plan
section 4.2 / invariant I-9:

- byte caps: popular-apps <= 64 KB, known-apps <= 96 KB,
  model <= 128 KB, combined <= 288 KB (raw, as shipped
  in the APK);
- known-apps is real packages only, disjoint from
  popular-apps case-insensitively, with the same domain
  list; no known row whose package name matches the
  encryption lexicon is labelled Finance (no allow list:
  unlike the audited popular table, this table is built
  from labels, so such a row is a labelling error);
- popular-apps is real packages only: strict package
  regex, zero case-insensitive duplicates, valid domain
  indexes, domain order identical to the Kotlin
  ``DikcizAppDomain`` enum;
- the model's projection hash matches the taxonomy
  table, feature names are token features (no raw prose:
  no spaces, no summary/description fields anywhere in
  the shipped assets), weights are int16-quantised, and
  the bounded icon prior can never clear the margin
  threshold on its own;
- provenance hashes match the shipped assets, the
  held-out fixture is real-only (zero synthetic rows)
  and every held-out package is in popular-apps (the
  lookup DW-7 must mask when evaluating);
- the audited label tables still line up with the alias
  catalog (every unhinted package labelled, every
  override naming a hinted package) and the Python hint
  map matches the Kotlin one, so the two cannot drift;
- no popular-app row whose package name matches the
  encryption lexicon (D29-2) is labelled Finance,
  unless it is on the audited allow list below (empty
  today): the popular table is the one route allowed
  to say Finance for an encryption name, so each such
  row needs a deliberate audit entry.
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
sys.path.insert(
    0, str(ROOT / "scripts/category_classifier")
)
from build_real_corpus import (  # noqa: E402
    DOMAINS, HINT_OVERRIDES, HINT_TO_DOMAIN, UNHINTED_LABELS,
    developer_group,
)
from train_category_classifier import (  # noqa: E402
    ICON_TOTAL_CAP, projection_hash,
)

POPULAR = ROOT / "app/src/dikciz/assets/categories/popular-apps-v1.json"
KNOWN = ROOT / "app/src/dikciz/assets/categories/known-apps-v1.json"
MODEL = ROOT / "app/src/dikciz/assets/categories/classifier-model-v1.json"
STUDENT = (
    ROOT / "app/src/dikciz/assets/categories"
    / "embedding-student-v1.bin"
)
EVAL = ROOT / "app/src/testDikcizDebug/resources/category-eval-v2.json"
PROVENANCE = (
    ROOT / "app/src/testDikcizDebug/resources"
    / "category-model-provenance-v1.json"
)
TAXONOMY_KT = (
    ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz"
    / "DikcizTaxonomyAxis.kt"
)
ALIAS_CATALOG = ROOT / "app/src/dikciz/assets/search/app-aliases.json"
PACKAGE_RE = re.compile(
    r"^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$"
)
FEATURE_RE = re.compile(r"^(pkg|label|char|desc|perm):\S+$")

# D29-2 encryption lexicon, mirroring
# DikcizClassifierLexicon (package segments only here:
# the popular table carries no labels). Ambiguous words
# (crypto, wallet, key, token, coin, vault, otp) are
# excluded on purpose.
ENCRYPTION_PREFIXES = (
    "pgp", "gpg", "openpgp", "gnupg", "encrypt", "decrypt",
)
ENCRYPTION_WHOLE = {
    "keyring", "openkeychain", "keychain", "kleopatra",
    "keepass", "yubikey", "authenticator", "totp", "2fa",
    "veracrypt", "cryptomator",
}
FINANCE_DOMAINS = {"banking", "payments_wallet", "investing_crypto"}
# Audited popular Finance rows whose package matches the
# lexicon. Empty today; adding one is a deliberate audit
# decision, recorded here with its reason.
AUDITED_ENCRYPTION_FINANCE = {}


def matches_encryption_package(package):
    # Mirror DikcizClassifierLexicon.segmentsOfWord for
    # package parts: raw part, camel parts, adjacent camel
    # parts rejoined (MyKeePass hides keepass), and
    # digit-boundary parts (authenticator2). The Kotlin
    # side also sees classifier tokens; every token that
    # could match the lexicon is already a segment here.
    segments = set()
    for part in package.split("."):
        if not part:
            continue
        segments.add(part.lower())
        for word in re.split(r"[^A-Za-z0-9]+", part):
            if not word:
                continue
            camel = re.sub(r"([a-z])([A-Z])", r"\1 \2", word)
            parts = [s for s in camel.split(" ") if s]
            for index in range(len(parts)):
                joined = ""
                for nxt in range(index, len(parts)):
                    joined += parts[nxt].lower()
                    if len(joined) > 13:
                        break
                    segments.add(joined)
        for segment in list(segments):
            split = re.sub(
                r"([0-9])([a-z])|([a-z])([0-9])",
                r"\1\3 \2\4", segment,
            )
            segments.update(s for s in split.split(" ") if s)
    return any(
        segment in ENCRYPTION_WHOLE
        or segment.startswith(ENCRYPTION_PREFIXES)
        for segment in segments
    )


def kotlin_domains():
    text = TAXONOMY_KT.read_text(encoding="utf-8")
    block = text.split("enum class DikcizAppDomain")[1]
    block = block.split("companion object")[0]
    return re.findall(r'\(\"([a-z_]+)\"\)', block)


def kotlin_hint_map():
    text = TAXONOMY_KT.read_text(encoding="utf-8")
    block = text.split("LEGACY_HINT_TO_DOMAIN")[1]
    block = block.split("LEGACY_TITLE_EQUIVALENTS")[0]
    pairs = re.findall(
        r'\"([a-z_]+)\" to DikcizAppDomain\.([A-Za-z]+)', block
    )
    enum_names = {
        name: domain
        for name, domain in zip(
            re.findall(
                r"^\s{4}([A-Z][A-Za-z]+)\(",
                text.split("enum class DikcizAppDomain")[1]
                .split("companion object")[0],
                re.MULTILINE,
            ),
            kotlin_domains(),
        )
    }
    return {hint: enum_names[name] for hint, name in pairs}


def main():
    errors = []

    def check(condition, message):
        if not condition:
            errors.append(message)

    popular_bytes = POPULAR.read_bytes().strip()
    known_bytes = KNOWN.read_bytes().strip()
    model_bytes = MODEL.read_bytes().strip()
    check(
        len(popular_bytes) <= 64 * 1024,
        f"popular-apps {len(popular_bytes)} B > 64 KB cap",
    )
    check(
        len(known_bytes) <= 96 * 1024,
        f"known-apps {len(known_bytes)} B > 96 KB cap",
    )
    check(
        len(model_bytes) <= 128 * 1024,
        f"classifier model {len(model_bytes)} B > 128 KB cap",
    )
    check(
        len(popular_bytes) + len(known_bytes)
        + len(model_bytes) <= 288 * 1024,
        "combined classifier assets > 288 KB cap",
    )
    def no_duplicate_keys(pairs):
        document = {}
        for key, value in pairs:
            check(
                key not in document,
                f"duplicate JSON key {key!r} in category asset",
            )
            document[key] = value
        return document

    popular = json.loads(
        popular_bytes, object_pairs_hook=no_duplicate_keys
    )
    known = json.loads(
        known_bytes, object_pairs_hook=no_duplicate_keys
    )
    model = json.loads(model_bytes)
    provenance = json.loads(PROVENANCE.read_text(encoding="utf-8"))
    fixture = json.loads(EVAL.read_text(encoding="utf-8"))

    check(popular.get("version") == 1, "popular-apps version != 1")
    check(known.get("version") == 1, "known-apps version != 1")
    check(
        set(known) == {"apps", "domains", "version"},
        "known-apps carries fields beyond apps/domains/version",
    )
    check(model.get("version") == 1, "model version != 1")
    check(
        popular.get("domains") == DOMAINS == kotlin_domains(),
        "popular-apps domains drifted from DikcizAppDomain",
    )
    check(
        known.get("domains") == DOMAINS == kotlin_domains(),
        "known-apps domains drifted from DikcizAppDomain",
    )
    check(
        model.get("domains") == DOMAINS,
        "model domains drifted from DikcizAppDomain",
    )
    check(
        model.get("projectionHash") == projection_hash(),
        "model projection hash mismatch",
    )

    apps = popular.get("apps", {})
    check(
        900 <= len(apps) <= 2400,
        f"popular-apps package count {len(apps)} outside "
        "900..2400 (D29-15: filled to the 64 KB cap)",
    )
    seen_lower = {}
    for package, domain_index in apps.items():
        check(
            bool(PACKAGE_RE.match(package)),
            f"bad packageName {package!r}",
        )
        lower = package.lower()
        check(
            lower not in seen_lower,
            f"case-duplicate package {package} vs "
            f"{seen_lower.get(lower)}",
        )
        seen_lower[lower] = package
        check(
            isinstance(domain_index, int)
            and 0 <= domain_index < len(DOMAINS),
            f"{package}: bad domain index {domain_index!r}",
        )

    known_apps = known.get("apps", {})
    check(
        len(known_apps) == 2609,
        f"known-apps package count {len(known_apps)} != 2609",
    )
    for package, domain_index in known_apps.items():
        check(
            bool(PACKAGE_RE.match(package)),
            f"bad known packageName {package!r}",
        )
        lower = package.lower()
        check(
            lower not in seen_lower,
            f"known package {package} duplicates "
            f"{seen_lower.get(lower)} in popular/known",
        )
        seen_lower[lower] = package
        check(
            isinstance(domain_index, int)
            and 0 <= domain_index < len(DOMAINS),
            f"{package}: bad known domain index {domain_index!r}",
        )
        if isinstance(domain_index, int) and                 0 <= domain_index < len(DOMAINS):
            check(
                not (DOMAINS[domain_index] in FINANCE_DOMAINS
                     and matches_encryption_package(package)),
                f"{package}: known Finance row matches the "
                "encryption lexicon",
            )

    # No raw prose in shipped assets.
    for name, asset in (("popular", popular), ("known", known),
                        ("model", model)):
        text = json.dumps(asset)
        check(
            '"summary"' not in text and '"description"' not in text,
            f"{name} asset carries raw prose fields",
        )
    features = model.get("features", {})
    check(bool(features), "model has no features")
    for feature, entries in features.items():
        check(
            bool(FEATURE_RE.match(feature)),
            f"bad feature name {feature!r}",
        )
        for domain_id, weight in entries:
            check(
                0 <= domain_id < len(DOMAINS),
                f"{feature}: bad domain id {domain_id}",
            )
            check(
                isinstance(weight, int)
                and -32768 <= weight <= 32767,
                f"{feature}: weight {weight} not int16",
            )
    check(
        len(model.get("bias", [])) == len(DOMAINS),
        "model bias length != domain count",
    )
    margin = model.get("marginThreshold", 0)
    icon_totals = {}
    for weights in model.get("iconWeights", {}).values():
        for domain, weight in weights.items():
            check(domain in DOMAINS, f"icon domain {domain}")
            icon_totals[domain] = (
                icon_totals.get(domain, 0) + abs(weight)
            )
    check(
        all(total <= ICON_TOTAL_CAP + 1e-9
            for total in icon_totals.values()),
        "icon prior exceeds total cap",
    )
    check(
        margin > ICON_TOTAL_CAP,
        "margin threshold must exceed icon cap "
        "(icon-only must abstain)",
    )
    for role, domain in model.get("manifestRoles", {}).items():
        check(domain in DOMAINS, f"manifest role {role}: {domain}")
    for category, domain in model.get(
        "androidCategoryToDomain", {}
    ).items():
        check(
            domain in DOMAINS,
            f"android category {category}: {domain}",
        )

    # Provenance pins the shipped bytes.
    import hashlib
    assets = provenance.get("assets", {})
    check(
        assets.get("popular-apps-v1.json", {}).get("sha256")
        == hashlib.sha256(popular_bytes).hexdigest(),
        "popular-apps sha256 != provenance",
    )
    check(
        assets.get("known-apps-v1.json", {}).get("sha256")
        == hashlib.sha256(known_bytes).hexdigest(),
        "known-apps sha256 != provenance",
    )
    check(
        assets.get("classifier-model-v1.json", {}).get("sha256")
        == hashlib.sha256(model_bytes).hexdigest(),
        "classifier model sha256 != provenance",
    )
    check(
        provenance.get("split", {}).get("syntheticInHeldOut") == 0,
        "provenance must record zero synthetic held-out rows",
    )

    held_out = fixture.get("heldOut", [])
    check(bool(held_out), "held-out fixture is empty")
    for row in held_out:
        check(
            row.get("source") in ("app-aliases", "fdroid"),
            f"held-out non-real row {row.get('packageName')}",
        )
        check(
            row.get("domain") in DOMAINS,
            f"held-out bad domain {row.get('domain')}",
        )
        check(
            row.get("packageName") in apps,
            f"held-out {row.get('packageName')} not in "
            "popular-apps (lookup masking impossible)",
        )
        check(
            "summary" not in row and "description" not in row,
            "held-out fixture carries raw prose",
        )
    check(
        len(held_out)
        == provenance.get("corpus", {}).get("heldOutPackages"),
        "held-out count != provenance",
    )


    # D29-15 locked test set: frozen before retraining,
    # developer-disjoint from popular/training/old-254.
    locked_path = (ROOT / "app/src/testDikcizDebug/resources"
                   / "category-test-v3.json")
    if locked_path.is_file():
        import hashlib as _hashlib
        locked = json.loads(locked_path.read_text(encoding="utf-8"))
        rows = locked.get("rows", [])
        canonical = json.dumps(
            rows, sort_keys=True, separators=(",", ":"),
            ensure_ascii=False).encode()
        check(_hashlib.sha256(canonical).hexdigest()
              == locked.get("rowsSha256"),
              "locked test rowsSha256 mismatch")
        check(len(rows) >= 400,
              f"locked test {len(rows)} rows < 400")
        buckets = {}
        for row in rows:
            buckets[row.get("bucket")] = buckets.get(row.get("bucket"), 0) + 1
            check(row.get("domain") in DOMAINS,
                  f"locked bad domain {row.get("domain")}")
            check(row.get("packageName") not in apps,
                  f"locked {row.get("domain")} in popular-apps")
            check("summary" not in row and "description" not in row,
                  "locked fixture carries raw prose")
        check(buckets.get("Finance", 0) >= 40,
              "locked Finance bucket < 40")
        check(buckets.get("Security & Privacy", 0) >= 40,
              "locked Security bucket < 40")
        locked_devs = {developer_group(r["packageName"]) for r in rows}
        popular_devs = {developer_group(pkg) for pkg in apps}
        check(not (locked_devs & popular_devs),
              "locked developers overlap popular/training: "
              f"{sorted(locked_devs & popular_devs)[:5]}")
        old_devs = {developer_group(r["packageName"]) for r in held_out}
        check(not (locked_devs & old_devs),
              "locked developers overlap old 254")
        devs_file = json.loads((ROOT / "scripts/category_classifier"
                                / "locked-developers-v3.json")
                               .read_text(encoding="utf-8"))
        check(set(devs_file.get("developers", [])) == locked_devs,
              "locked-developers-v3.json drifted from locked rows")
        print(f"locked test v3: {len(rows)} rows, "
              f"Finance {buckets.get("Finance", 0)}, "
              f"Security {buckets.get("Security & Privacy", 0)}")

    # Embedding student pack: header, size formula,
    # CRC, bucket names, thresholds, provenance hash.
    import struct as _struct
    import zlib as _zlib
    pack = STUDENT.read_bytes()
    check(len(pack) <= 5_000_000, "student pack > 5 MB cap")
    check(pack[:4] == b"DKEM", "student pack magic")
    if len(pack) >= 68 and pack[:4] == b"DKEM":
        version, bits, dim, labels = _struct.unpack_from(
            "<HBBH", pack, 4)
        n_ngram, n_piece = _struct.unpack_from("<II", pack, 12)
        total_len, = _struct.unpack_from("<I", pack, 28)
        tau_finance, tau_abstain = _struct.unpack_from(
            "<dd", pack, 32)
        check(version == 1 and bits == 8, "student version/bits")
        check(labels == 20 and dim > 0, "student labels/dim")
        check(total_len == len(pack), "student length field")
        check(0 <= tau_finance <= 1, "student tauFinance range")
        check(0 <= tau_abstain <= 1, "student tauAbstain range")
        check(pack[48:64] == b"\x00" * 16, "student reserved")
        stored_crc, = _struct.unpack_from(
            "<I", pack, len(pack) - 4)
        check(
            _zlib.crc32(pack[:-4]) & 0xFFFFFFFF == stored_crc,
            "student CRC-32",
        )
        offset = 64
        names = []
        for _ in range(20):
            length = pack[offset]
            offset += 1
            names.append(
                pack[offset:offset + length].decode("utf-8"))
            offset += length
        check(
            names == [
                "AI", "Communication", "Dev", "Education",
                "Entertainment", "Finance", "Food & Dining",
                "Games", "Health", "Home", "Media", "News",
                "Photos & Camera", "Productivity", "Security",
                "Shopping", "Social", "System", "Travel",
                "Utilities",
            ],
            "student bucket names/order",
        )
        expected = (
            offset + (n_ngram + n_piece) * (12 + dim + 20)
            + 80 * dim + 80 + 4
        )
        check(expected == len(pack), "student size formula")
        check(
            assets.get("embedding-student-v1.bin", {})
            .get("sha256")
            == hashlib.sha256(pack).hexdigest(),
            "student sha256 != provenance",
        )
        print(
            f"embedding student: {len(pack)} B, d={dim}, "
            f"{n_ngram} n-grams, {n_piece} pieces, "
            f"tauFinance={tau_finance:.4f}, "
            f"tauAbstain={tau_abstain:.4f}"
        )

    # Audited label tables still line up with the catalog.
    catalog = json.loads(ALIAS_CATALOG.read_text(encoding="utf-8"))
    hinted = {}
    unhinted = set()
    for entry in catalog["entries"]:
        if entry.get("categoryHint"):
            hinted[entry["packageName"]] = entry["categoryHint"]
        else:
            unhinted.add(entry["packageName"])
    check(
        set(UNHINTED_LABELS) == unhinted,
        "UNHINTED_LABELS drifted from catalog unhinted set: "
        f"missing {sorted(unhinted - set(UNHINTED_LABELS))[:5]} "
        f"extra {sorted(set(UNHINTED_LABELS) - unhinted)[:5]}",
    )
    check(
        set(HINT_OVERRIDES) <= set(hinted),
        "HINT_OVERRIDES names a non-hinted package: "
        f"{sorted(set(HINT_OVERRIDES) - set(hinted))[:5]}",
    )
    check(
        all(domain in DOMAINS for domain in UNHINTED_LABELS.values()),
        "UNHINTED_LABELS has a bad domain",
    )
    check(
        all(domain in DOMAINS for domain in HINT_OVERRIDES.values()),
        "HINT_OVERRIDES has a bad domain",
    )
    check(
        kotlin_hint_map() == HINT_TO_DOMAIN,
        "Kotlin LEGACY_HINT_TO_DOMAIN drifted from Python "
        "HINT_TO_DOMAIN",
    )

    # D29-2: popular Finance rows matching the encryption
    # lexicon must be audited individually.
    for package, domain_index in sorted(apps.items()):
        if not isinstance(domain_index, int):
            continue
        if not (0 <= domain_index < len(DOMAINS)):
            continue
        domain = DOMAINS[domain_index]
        if domain in FINANCE_DOMAINS and \
                matches_encryption_package(package):
            print(
                f"popular Finance lexicon match: {package} "
                f"-> {domain}"
            )
            check(
                package in AUDITED_ENCRYPTION_FINANCE,
                f"{package}: popular Finance row matches the "
                "encryption lexicon and is not on the "
                "audited allow list",
            )

    if errors:
        for error in errors[:50]:
            print(f"FAIL {error}")
        print(f"check-category-model: {len(errors)} errors")
        return 1
    print(
        f"check-category-model OK: popular {len(apps)} packages "
        f"{len(popular_bytes)} B, known {len(known_apps)} packages "
        f"{len(known_bytes)} B, model {len(features)} features "
        f"{len(model_bytes)} B, held-out {len(held_out)} real rows, "
        f"margin {margin} > icon cap {ICON_TOTAL_CAP}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
