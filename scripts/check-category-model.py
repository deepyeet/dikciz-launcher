#!/usr/bin/env python3
"""Gate the DW-6 category classifier assets.

Enforces the honesty and size contract from plan
section 4.2 / invariant I-9:

- byte caps: popular-apps <= 64 KB, model <= 128 KB,
  combined <= 192 KB (raw, as shipped in the APK);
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
    DOMAINS, HINT_OVERRIDES, HINT_TO_DOMAIN,
    INFORMATIVE_PERMISSIONS, UNHINTED_LABELS,
    developer_group, fdroid_domain, load_alias_corpus,
)
from train_category_classifier import (  # noqa: E402
    ICON_TOTAL_CAP, projection_hash,
)
from asset_codec_v2 import (  # noqa: E402
    decode_model_features, decode_popular,
)

POPULAR = ROOT / "app/src/dikciz/assets/categories/popular-apps-v1.json"
MODEL = ROOT / "app/src/dikciz/assets/categories/classifier-model-v1.json"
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
FEATURE_RE = re.compile(
    r"^(pkg|pkg_sub|label|char|cjk|desc|perm|main_act):\S+$")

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
    block = block.split(chr(10) + "        )")[0]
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
    model_bytes = MODEL.read_bytes().strip()
    check(
        len(popular_bytes) <= 64 * 1024,
        f"popular-apps {len(popular_bytes)} B > 64 KB cap",
    )
    check(
        len(model_bytes) <= 128 * 1024,
        f"classifier model {len(model_bytes)} B > 128 KB cap",
    )
    check(
        len(popular_bytes) + len(model_bytes) <= 192 * 1024,
        "combined classifier assets > 192 KB cap",
    )
    popular = json.loads(popular_bytes)
    model = json.loads(model_bytes)
    provenance = json.loads(PROVENANCE.read_text(encoding="utf-8"))
    fixture = json.loads(EVAL.read_text(encoding="utf-8"))

    # CL-5: v1 and v2 asset formats both gate.
    check(popular.get("version") in (1, 2),
          "popular-apps version not in (1, 2)")
    check(model.get("version") in (1, 2),
          "model version not in (1, 2)")
    check(
        popular.get("domains") == DOMAINS == kotlin_domains(),
        "popular-apps domains drifted from DikcizAppDomain",
    )
    check(
        model.get("domains") == DOMAINS,
        "model domains drifted from DikcizAppDomain",
    )
    check(
        model.get("projectionHash") == projection_hash(),
        "model projection hash mismatch",
    )

    try:
        apps = decode_popular(popular)
    except (ValueError, KeyError, TypeError) as error:
        apps = {}
        check(False, f"popular-apps undecodable: {error}")
    upper = 3400 if popular.get("version") == 2 else 2400
    check(
        900 <= len(apps) <= upper,
        f"popular-apps package count {len(apps)} outside "
        f"900..{upper} (filled to the 64 KB cap)",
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

    # No raw prose in shipped assets.
    for name, asset in (("popular", popular), ("model", model)):
        text = json.dumps(asset)
        check(
            '"summary"' not in text and '"description"' not in text,
            f"{name} asset carries raw prose fields",
        )
    try:
        features = decode_model_features(model)
    except (ValueError, KeyError, TypeError) as error:
        features = {}
        check(False, f"model features undecodable: {error}")
    check(bool(features), "model has no features")
    # CL-5/CL-8 optional hierarchical fields, if present.
    if "bucketTemperature" in model:
        check(isinstance(model["bucketTemperature"], (int, float))
              and model["bucketTemperature"] > 0,
              "bucketTemperature must be positive")
    if "minBucketProb" in model:
        check(isinstance(model["minBucketProb"], (int, float))
              and 0 <= model["minBucketProb"] <= 1,
              "minBucketProb outside 0..1")
    if "subwordMorphemes" in model:
        morphs = model["subwordMorphemes"]
        check(isinstance(morphs, list)
              and all(isinstance(m, str) and m for m in morphs),
              "subwordMorphemes must be non-empty strings")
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
        # CL-11: a v2 held-out row whose developer is in
        # the sealed v4a set must stay OUT of popular
        # (locked-developer exclusion outranks the old
        # masking contract; eval masks by construction).
        locked_devs_path = (ROOT / "scripts/category_classifier"
                            / "locked-developers-v4.json")
        locked_devs = set(json.loads(
            locked_devs_path.read_text(encoding="utf-8"))
            ["developers"]) if locked_devs_path.is_file() else set()
        check(
            row.get("packageName") in apps
            or developer_group(row.get("packageName", ""))
            in locked_devs,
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

    # CL-1: taxonomy rubric covers every domain/bucket,
    # alias display names are 1:1 with the catalog, and
    # the Discord/PassAndroid boundary labels hold.
    rubric_path = (ROOT / "scripts/category_classifier"
                   / "TAXONOMY_RUBRIC.md")
    check(rubric_path.is_file(), "TAXONOMY_RUBRIC.md missing")
    if rubric_path.is_file():
        rubric = rubric_path.read_text(encoding="utf-8")
        for domain in DOMAINS:
            check(domain in rubric,
                  f"rubric missing domain {domain}")
    names_path = (ROOT / "scripts/category_classifier"
                  / "alias-display-names-v1.json")
    check(names_path.is_file(),
          "alias-display-names-v1.json missing")
    if names_path.is_file():
        display = json.loads(
            names_path.read_text(encoding="utf-8"))
        names = display.get("names", {})
        catalog_packages = {
            entry["packageName"]
            for entry in catalog["entries"]
        }
        check(set(names) == catalog_packages,
              "display names not 1:1 with alias catalog: "
              f"missing {sorted(catalog_packages - set(names))[:5]} "
              f"extra {sorted(set(names) - catalog_packages)[:5]}")
        curated = 0
        for package, row in names.items():
            name = row.get("name", "")
            check(1 <= len(name) <= 40
                  and len(name.split()) <= 6,
                  f"display name prose-like: {package} {name!r}")
            check(row.get("source") in (
                "S1-fdroid", "S2-wikidata", "S3-lawnicons",
                "S4-arcticons", "curated-audit"),
                f"display name bad source: {package}")
            curated += row.get("source") == "curated-audit"
        check(curated <= 47,
              f"curated-audit display names {curated} > 47")
    alias_domains = {
        row["packageName"]: row["domain"]
        for row in load_alias_corpus()
    }
    check(alias_domains.get("com.discord") == "messaging",
          "Discord must label messaging (rubric rule 2)")
    check(alias_domains.get("org.ligi.passandroid")
          == "transit_rideshare",
          "PassAndroid must label transit (rubric rule 1)")
    check(fdroid_domain("me.hackerchick.catima",
                        ["Pass Wallet"], "Catima", "")
          == "groceries_deals",
          "Catima must label groceries_deals")
    check(fdroid_domain("example.unknown.passwallet",
                        ["Pass Wallet"], "Unknown", "") is None,
          "unknown Pass Wallet must be ambiguous, not Finance")

    # CL-4: sealed v4a commitment (no locked rows in
    # git), phone sets, Dev-CV firewall.
    commitment_path = (ROOT / "scripts/category_classifier"
                       / "locked-v4-commitment.json")
    check(commitment_path.is_file(),
          "locked-v4-commitment.json missing")
    if commitment_path.is_file():
        commitment = json.loads(
            commitment_path.read_text(encoding="utf-8"))
        devs_v4 = json.loads((
            ROOT / "scripts/category_classifier"
            / "locked-developers-v4.json").read_text(
                encoding="utf-8"))["developers"]
        check(devs_v4 == sorted(set(devs_v4)),
              "locked-developers-v4 not sorted unique")
        check(commitment["nRows"] == len(devs_v4),
              "commitment nRows != locked developers "
              "(one row per developer)")
        check(sum(commitment["bucketCounts"].values())
              == commitment["nRows"],
              "commitment bucketCounts do not sum to nRows")
        check(len(commitment["bucketCounts"]) == 14,
              "commitment must cover all 14 buckets")
        check(commitment["nonLatinRows"] >= 80,
              "locked non-Latin rows < 80")
        check(commitment["acceptableSecondaryRows"]
              <= 0.15 * commitment["nRows"],
              "acceptable secondary rows > 15%")
        check(len(commitment["sealedFileSha256"]) == 64
              and len(commitment["sealedRowsSha256"]) == 64,
              "commitment SHA-256 malformed")
        sealed_in_repo = list(ROOT.rglob("category-test-v4*.json"))
        check(not sealed_in_repo,
              f"sealed locked rows inside repo: {sealed_in_repo}")
        phone = json.loads((
            ROOT / "app/src/testDikcizDebug/resources"
            / "category-phone-sets-v1.json").read_text(
                encoding="utf-8"))["rows"]
        check(len(phone) == 700,
              f"phone sets {len(phone)} rows != 700")
        personas = {}
        for row in phone:
            personas.setdefault(row["persona"], []).append(row)
        check(len(personas) == 5, "phone personas != 5")
        for persona, part in personas.items():
            tail = [row for row in part if row["tail"]]
            check(len(part) == 140,
                  f"{persona} {len(part)} rows != 140")
            check(len(tail) >= 0.40 * len(part),
                  f"{persona} tail < 40%")
            check(all(row["packageName"] not in apps
                      for row in tail),
                  f"{persona} tail row in popular-apps")
        dev_cv = json.loads((
            ROOT / "app/src/testDikcizDebug/resources"
            / "category-dev-cv-v1.json").read_text(
                encoding="utf-8"))["rows"]
        check(len(dev_cv) == 2200,
              f"dev-cv {len(dev_cv)} rows != 2200")
        check({row["fold"] for row in dev_cv} == {0, 1, 2, 3, 4},
              "dev-cv folds != 0..4")
        locked_dev_set = set(devs_v4)
        check(not any(
            row["developerGroup"] in locked_dev_set
            for row in dev_cv if row["source"] != "S0-aliases"),
            "dev-cv overlaps locked developers")
        check(not any(
            developer_group(row["packageName"]) in locked_dev_set
            for row in phone if row["tail"]),
            "phone tail overlaps locked developers")
        v23_packages = set()
        for fixture, key in [
                ("category-eval-v2.json", "heldOut"),
                ("category-test-v3.json", "rows")]:
            data = json.loads((
                ROOT / "app/src/testDikcizDebug/resources"
                / fixture).read_text(encoding="utf-8"))
            v23_packages |= {row["packageName"].lower()
                             for row in data[key]}
        check(not any(
            row["packageName"].lower() in v23_packages
            for row in dev_cv if row["source"] != "S0-aliases"),
            "dev-cv overlaps v2/v3 packages")

    # CL-6: informative-permission parity Kotlin <-> Python.
    extractor_kt = (
        ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz"
        / "DikcizAppFeatureExtractor.kt").read_text(encoding="utf-8")
    block = extractor_kt.split("val INFORMATIVE_PERMISSIONS = setOf(")[1]
    block = block.split(chr(10) + "        )")[0]
    kotlin_perms = set(re.findall(r'"([A-Z_]+)"', block))
    # HEALTH_SUMMARY_BIT is referenced by constant, not literal.
    if "HEALTH_SUMMARY_BIT" in block:
        kotlin_perms.add("HEALTH_CONNECT")
    check(kotlin_perms == INFORMATIVE_PERMISSIONS,
          "informative permissions drifted: "
          f"kotlin-only {sorted(kotlin_perms - INFORMATIVE_PERMISSIONS)} "
          f"python-only {sorted(INFORMATIVE_PERMISSIONS - kotlin_perms)}")
    check(len(INFORMATIVE_PERMISSIONS) == 22,
          "informative permissions != 22")

    # CL-10: augmentation-v2 diversity + firewall, and
    # CL-9/CL-10 ablations record completeness.
    aug_path = (ROOT / "scripts/category_classifier"
                / "augmentation-v2.json")
    if aug_path.is_file():
        import itertools as _it
        import statistics as _stats
        from tokenizer_v2 import tokens as _tokens
        aug = json.loads(aug_path.read_text(encoding="utf-8"))
        aug_rows = aug["rows"]
        check(len(aug_rows) == 2000,
              f"augmentation-v2 rows {len(aug_rows)} != 2000")
        check(all(row.get("synthetic") is True
                  for row in aug_rows),
              "augmentation-v2 row not synthetic:true")
        aug_packages = {row["packageName"].lower()
                        for row in aug_rows}
        check(all(pkg.startswith("synthetic.")
                  for pkg in aug_packages),
              "augmentation-v2 non-synthetic package")
        check(not (aug_packages & {pkg.lower() for pkg in apps}),
              "augmentation-v2 overlaps popular-apps")
        check(not (aug_packages & {row["packageName"].lower()
                                   for row in dev_cv}),
              "augmentation-v2 overlaps Dev-CV")
        check(not (aug_packages & {row["packageName"].lower()
                                   for row in phone}),
              "augmentation-v2 overlaps phone sets")
        by_domain = {}
        for row in aug_rows:
            check(row["domain"] in DOMAINS,
                  f"augmentation-v2 bad domain {row['domain']}")
            by_domain.setdefault(row["domain"], []).append(
                _tokens(row["name"])
                | _tokens(row["description"]))
        medians, maximum = [], 0.0
        for sets in by_domain.values():
            values = [len(a & b) / len(a | b)
                      for a, b in _it.combinations(sets, 2)]
            medians.append(_stats.median(values))
            maximum = max(maximum, max(values))
        check(_stats.median(medians) < 0.25,
              "augmentation-v2 jaccard median >= 0.25")
        check(maximum < 0.55,
              "augmentation-v2 jaccard max >= 0.55")
    ablations_path = (ROOT / ".testing/classifier-dec29"
                      / "ablations.json")
    if ablations_path.is_file():
        ablations = json.loads(
            ablations_path.read_text(encoding="utf-8"))
        seen = {record["experiment"]
                for record in ablations["records"]}
        check(all(f"EXP-{i}" in seen for i in range(17)),
              f"ablations.json missing experiments: {seen}")
        check("finalConfig" in ablations["winners"],
              "ablations.json has no finalConfig")
    # CL-11: popular table must not contain locked-v4
    # developers (candidate rebuild contract).
    if commitment_path.is_file():
        # Enforced for candidate provenance only: the
        # base shipped table predates the v4 commitment
        # and overlaps it; CL-13 gate failure reverted
        # to that base, which must stay checkable.
        provenance = json.loads((
            ROOT / "app/src/testDikcizDebug/resources"
            / "category-model-provenance-v1.json"
        ).read_text(encoding="utf-8"))
        popular_devs = {developer_group(pkg) for pkg in apps}
        overlap = sorted(popular_devs & set(devs_v4))
        if "candidateDec29" in provenance:
            check(not overlap,
                  "popular-apps overlaps locked-v4 "
                  f"developers: {overlap[:5]}")
        elif overlap:
            print("note: base popular-apps overlaps "
                  f"{len(overlap)} locked-v4 developers "
                  "(pre-commitment shipped table)")

    # CL-7: default morpheme parity Kotlin <-> Python.
    from tokenizer_v2 import DEFAULT_MORPHEMES
    classifier_kt = (
        ROOT / "app/src/dikciz/kotlin/org/fossify/home/dikciz"
        / "DikcizCategoryClassifierV2.kt").read_text(encoding="utf-8")
    morph_block = classifier_kt.split(
        "val DEFAULT_MORPHEMES = listOf(")[1].split(")")[0]
    kotlin_morphs = re.findall(r'"([a-z]+)"', morph_block)
    check(kotlin_morphs == DEFAULT_MORPHEMES,
          "default morphemes drifted Kotlin vs Python")

    if errors:
        for error in errors[:50]:
            print(f"FAIL {error}")
        print(f"check-category-model: {len(errors)} errors")
        return 1
    print(
        f"check-category-model OK: popular {len(apps)} packages "
        f"{len(popular_bytes)} B, model {len(features)} features "
        f"{len(model_bytes)} B, held-out {len(held_out)} real rows, "
        f"margin {margin} > icon cap {ICON_TOTAL_CAP}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
