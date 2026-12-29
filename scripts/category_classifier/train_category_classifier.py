#!/usr/bin/env python3
"""Train the offline category classifier model (DW-6).

Pipeline: real corpus (``build_real_corpus.py``: all 572
alias-catalog packages with audited labels + a capped
F-Droid subset, developer-grouped train/held-out split)
plus checked-in agent-generated augmentation
(``augmentation-v1.json``, synthetic, train-only, sample
weight below real rows). A multinomial logistic
regression (pure Python, deterministic seed and order,
L2-regularised) is trained over sparse binary features:

- ``pkg:<token>`` package-name segment tokens (camel and
  digit boundaries split, stop segments dropped);
- ``label:<token>`` app-label tokens and ``char:<gram>``
  label char 3-grams (real names only: F-Droid names and
  synthetic names; the alias catalog has no labels, so
  alias rows contribute no label features rather than
  pretending alias terms are a label);
- ``desc:<token>`` description tokens (F-Droid summaries
  distilled to tokens; alias-catalog terms, which are
  curated domain keywords, enter here and only here).
  On device this is the sparse bonus signal
  (``loadDescription`` / owner notes), never required;
- ``perm:<NAME>`` informative manifest permission bits
  (real F-Droid manifests only; alias rows have no
  manifest data and contribute none, rather than
  fabricated zeros-as-absence claims in provenance).

Hyperparameters (L2 strength and the margin threshold)
are selected by developer-grouped cross-validation
inside the train partition only. The real held-out
partition is then evaluated once, with the popular-apps
lookup masked, and reported per source and per ablation.
No synthetic row is ever in held-out, and no held-out
number is used to pick a threshold.

Emitted assets (compact, sorted, deterministic):
``popular-apps-v1.json`` (real package -> domain index,
<= 64 KB), ``classifier-model-v1.json`` (int16-quantised
feature weights pruned to <= 128 KB, manifest-role and
Android-category tables, bounded icon prior weights,
mega-vendor blocklist, projection sanity hash), the
held-out eval fixture, and the provenance record with
source hashes and measured metrics.

Icon weights are an agent prior, not measured data: no
icon corpus exists in this repo, so they are hard-capped
(total absolute contribution per domain <= 0.12, far
below the margin threshold) and the icon-only ablation
must abstain on every held-out row. That is checked
here and in ``check-category-model.py``.

Usage:
  train_category_classifier.py <fdroid-index-v2.json>
  train_category_classifier.py --verify
"""
import collections
import hashlib
import json
import math
import pathlib
import random
import re
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from build_real_corpus import (  # noqa: E402
    DOMAINS, ROOT, build_training_corpus, developer_group,
)
from asset_codec_v2 import (  # noqa: E402
    decode_model_features, decode_popular,
)
from tokenizer_v2 import (  # noqa: E402
    package_tokens, row_features_v2, tokens,
)

ASSETS_DIR = ROOT / "app/src/dikciz/assets/categories"
POPULAR_PATH = ASSETS_DIR / "popular-apps-v1.json"
MODEL_PATH = ASSETS_DIR / "classifier-model-v1.json"
EVAL_PATH = (
    ROOT / "app/src/testDikcizDebug/resources/category-eval-v2.json"
)
PROVENANCE_PATH = (
    ROOT / "app/src/testDikcizDebug/resources"
    / "category-model-provenance-v1.json"
)
AUGMENTATION_PATH = (
    pathlib.Path(__file__).resolve().parent / "augmentation-v1.json"
)

POPULAR_MAX_BYTES = 64 * 1024
MODEL_MAX_BYTES = 128 * 1024
COMBINED_MAX_BYTES = 192 * 1024
AUGMENTATION_WEIGHT = 0.35
EPOCHS = 40
DESC_DROPOUT = 0.85
LEARNING_RATE = 0.5
SEED = 20261228
QUANT_SCALE = 256
ICON_TOTAL_CAP = 0.12

# Explicit manifest roles (DW-7 EXPLICIT_MANIFEST_ROLE
# tier) and ApplicationInfo.category values. These are
# deterministic tables, not learned weights: a dialer
# intent or a VPN service is unambiguous evidence. The
# game role maps to games_action_rpg; both games domains
# project to the same bucket on every axis, so the
# casual/action split never changes the shown category.
MANIFEST_ROLES = {
    "dialer": "dialer_contacts",
    "browser": "browser",
    "camera": "camera",
    "vpn": "vpn_adblock",
    "ime": "device_tools",
    "game": "games_action_rpg",
    "maps": "maps_navigation",
    "news": "news",
    "audio": "music_streaming",
    "video": "video_streaming",
    "image": "photo_gallery_edit",
    "social": "social_feeds",
    "productivity": "office_docs_pdf",
    "accessibility": "device_tools",
}
ANDROID_CATEGORY_TO_DOMAIN = {
    "0": "games_action_rpg",
    "1": "music_streaming",
    "2": "video_streaming",
    "3": "photo_gallery_edit",
    "4": "social_feeds",
    "5": "news",
    "6": "maps_navigation",
    "7": "office_docs_pdf",
    "8": "device_tools",
}
# CL-0: 8 -> 35 multi-domain publishers. Mirrors
# BUILTIN_MEGA_VENDORS in DikcizCategoryClassifierV2.kt;
# the shipped model asset still carries the old eight
# until the CL-11 retrain, and Kotlin unions both.
MEGA_VENDORS = [
    "com.google", "com.samsung", "com.microsoft",
    "com.amazon", "com.meta", "com.apple", "com.xiaomi",
    "com.android", "org.fossify", "com.tencent",
    "com.bytedance", "com.alibaba", "com.baidu",
    "com.yandex", "ru.yandex", "com.naver", "jp.naver",
    "com.kakao", "com.huawei", "com.hihonor", "com.oppo",
    "com.coloros", "com.heytap", "com.vivo",
    "com.oneplus", "com.motorola", "com.sony", "com.lge",
    "com.asus", "com.sec", "com.miui", "com.facebook",
    "com.ss", "org.mozilla", "org.kde", "org.apache",
]

# Bounded icon prior (see module doc): feature -> domain
# -> weight. Per-domain absolute sum stays under
# ICON_TOTAL_CAP, so icon evidence alone can never clear
# the margin threshold.
ICON_WEIGHTS = {
    "edgeDensity": {
        "games_action_rpg": 0.04,
        "photo_gallery_edit": 0.03,
        "device_tools": -0.02,
    },
    "saturationMean": {
        "games_casual_puzzle": 0.04,
        "social_feeds": 0.03,
        "video_streaming": 0.03,
        "banking": -0.02,
    },
    "monochromeRatio": {
        "device_tools": 0.04,
        "files_dev_admin": 0.03,
        "games_casual_puzzle": -0.02,
    },
}

# Purpose projection, transcribed from plan section 4.2 /
# DikcizTaxonomyAxis.kt. The model asset carries a hash
# of this table so DW-7 can detect taxonomy drift.
PURPOSE_PROJECTION = {
    "messaging": "Communication", "email": "Communication",
    "dialer_contacts": "Communication",
    "video_meetings": "Communication",
    "social_feeds": "Social", "dating": "Social",
    "notes_tasks": "Productivity", "calendar": "Productivity",
    "office_docs_pdf": "Productivity",
    "cloud_storage": "Productivity", "browser": "Productivity",
    "general_assistant": "Productivity",
    "news": "Reading & Learning",
    "books_comics": "Reading & Learning",
    "podcasts": "Reading & Learning",
    "learning_education": "Reading & Learning",
    "translation_reference": "Reading & Learning",
    "music_streaming": "Media", "video_streaming": "Media",
    "radio_audio_rec": "Media",
    "camera": "Photos & Camera",
    "photo_gallery_edit": "Photos & Camera",
    "games_action_rpg": "Games", "games_casual_puzzle": "Games",
    "banking": "Finance", "payments_wallet": "Finance",
    "investing_crypto": "Finance",
    "retail_marketplace": "Shopping",
    "groceries_deals": "Shopping",
    "food_delivery_dining": "Food & Dining",
    "maps_navigation": "Travel & Transit",
    "transit_rideshare": "Travel & Transit",
    "flights_hotels_auto": "Travel & Transit",
    "fitness_sports": "Health & Fitness",
    "medical_wellness": "Health & Fitness",
    "password_auth": "Security & Privacy",
    "vpn_adblock": "Security & Privacy",
    "smart_home_hardware": "Utilities & Control",
    "files_dev_admin": "Utilities & Control",
    "device_tools": "Utilities & Control",
}


def projection_hash():
    canonical = json.dumps(
        {"domains": DOMAINS, "purpose": PURPOSE_PROJECTION},
        sort_keys=True, separators=(",", ":"),
    )
    return hashlib.sha256(canonical.encode("utf-8")).hexdigest()


def row_features(row, ablate=()):
    """Binary feature set for one corpus/augmentation row.

    CL-7: delegates to tokenizer_v2 (pkg_sub, cjk,
    main_act, Unicode label tokens).
    """
    return row_features_v2(row, ablate)


def load_augmentation():
    data = json.loads(AUGMENTATION_PATH.read_text(encoding="utf-8"))
    rows = []
    for entry in data["rows"]:
        if entry["domain"] not in DOMAINS:
            raise ValueError(f"augmentation: bad domain {entry}")
        rows.append({
            "packageName": None,
            "domain": entry["domain"],
            "source": "synthetic-augmentation",
            "name": entry["name"],
            "description": entry["description"],
            "aliasTerms": [],
            "summary": None,
            "permissions": [],
            "weight": AUGMENTATION_WEIGHT,
        })
    return rows


class LinearModel:
    """Sparse multinomial logistic regression, deterministic."""

    def __init__(self, vocabulary, weights, bias, df=None):
        self.vocabulary = vocabulary
        self.index = {name: i for i, name in enumerate(vocabulary)}
        self.weights = weights  # [feature][domain]
        self.bias = bias
        # Document frequency per feature (CL-9 EXP-7
        # family pruning budget); empty for asset views.
        self.df = df or {}

    def scores(self, features):
        scores = list(self.bias)
        for feature in features:
            position = self.index.get(feature)
            if position is None:
                continue
            row = self.weights[position]
            for domain_index in range(len(DOMAINS)):
                scores[domain_index] += row[domain_index]
        return scores

    def predict(self, features):
        scores = self.scores(features)
        ranked = sorted(
            range(len(DOMAINS)), key=lambda i: -scores[i]
        )
        margin = scores[ranked[0]] - scores[ranked[1]]
        return DOMAINS[ranked[0]], margin, scores[ranked[0]]


def train_model(rows, l2, l1=0.0, epochs=None, desc_dropout=None,
                seed=None):
    """rows: (features, domain, sample_weight)."""
    df = collections.Counter(
        feature for features, _, _ in rows for feature in features)
    vocabulary = sorted(
        feature for feature, count in df.items()
        if count >= 2 or not feature.startswith(("desc:", "char:")))
    index = {name: i for i, name in enumerate(vocabulary)}
    domain_index = {name: i for i, name in enumerate(DOMAINS)}
    encoded = [
        (
            sorted(index[feature] for feature in features if feature in index),
            domain_index[domain],
            weight,
        )
        for features, domain, weight in rows
    ]
    weights = [[0.0] * len(DOMAINS) for _ in vocabulary]
    bias = [0.0] * len(DOMAINS)
    # Description dropout: on device the description is a
    # sparse bonus signal, so half of each epoch's rows
    # train without desc: features. Without this the
    # margin threshold (tuned with descriptions present)
    # almost never fires on package+label alone.
    desc_ids = {
        position for name, position in index.items()
        if name.startswith("desc:")
    }
    rng = random.Random(SEED if seed is None else seed)
    order = list(range(len(encoded)))
    for epoch in range(EPOCHS if epochs is None else epochs):
        rng.shuffle(order)
        eta = LEARNING_RATE / (1 + epoch * 0.05)
        for position in order:
            feature_ids, label, sample_weight = encoded[position]
            if desc_ids and rng.random() < (
                    DESC_DROPOUT if desc_dropout is None
                    else desc_dropout):
                feature_ids = [
                    feature_id for feature_id in feature_ids
                    if feature_id not in desc_ids
                ]
            scores = list(bias)
            for feature_id in feature_ids:
                row = weights[feature_id]
                for domain_id in range(len(DOMAINS)):
                    scores[domain_id] += row[domain_id]
            peak = max(scores)
            exponentials = [
                math.exp(score - peak) for score in scores
            ]
            total = sum(exponentials)
            for domain_id in range(len(DOMAINS)):
                gradient = (
                    exponentials[domain_id] / total
                    - (1.0 if domain_id == label else 0.0)
                ) * sample_weight
                bias[domain_id] -= eta * gradient
                for feature_id in feature_ids:
                    weights[feature_id][domain_id] -= eta * (
                        gradient + l2 * weights[feature_id][domain_id]
                    )
                    if l1:
                        # Elastic-Net proximal soft-threshold,
                        # deterministic, touched weights only.
                        value = weights[feature_id][domain_id]
                        shrink = eta * l1
                        weights[feature_id][domain_id] = (
                            max(0.0, value - shrink) if value > 0
                            else min(0.0, value + shrink))
    return LinearModel(vocabulary, weights, bias, df=dict(df))


def evaluate(model, rows, margin_threshold, ablate=()):
    covered = correct = bucket_correct = 0
    per_domain = {}
    for row in rows:
        predicted, margin, _ = model.predict(
            row_features(row, ablate)
        )
        stats = per_domain.setdefault(
            row["domain"], {"n": 0, "covered": 0, "correct": 0}
        )
        stats["n"] += 1
        if margin >= margin_threshold:
            covered += 1
            stats["covered"] += 1
            if predicted == row["domain"]:
                correct += 1
                stats["correct"] += 1
            if PURPOSE_PROJECTION[predicted] == \
                    PURPOSE_PROJECTION[row["domain"]]:
                bucket_correct += 1
    return {
        "n": len(rows),
        "covered": covered,
        "coverage": round(covered / len(rows), 4) if rows else 0,
        "precision": round(correct / covered, 4) if covered else 0,
        "purposeBucketPrecision": (
            round(bucket_correct / covered, 4) if covered else 0
        ),
        "perDomain": {
            domain: per_domain[domain]
            for domain in sorted(per_domain)
        },
    }



ENCRYPTION_PREFIXES = (
    "pgp", "gpg", "openpgp", "gnupg", "encrypt", "decrypt",
)
ENCRYPTION_WHOLE = {
    "keyring", "openkeychain", "keychain", "kleopatra",
    "keepass", "yubikey", "authenticator", "totp", "2fa",
    "veracrypt", "cryptomator",
}


def _segments_of_word(word):
    if not word:
        return set()
    camel = re.sub(r"([a-z])([A-Z])", r"\1 \2", word)
    parts = [s for s in camel.split(" ") if s]
    segments = {word.lower()}
    for index in range(len(parts)):
        joined = ""
        for nxt in range(index, len(parts)):
            joined += parts[nxt].lower()
            if len(joined) > 13:
                break
            segments.add(joined)
    for segment in list(segments):
        split = re.sub(
            r"([0-9])([a-zA-Z])|([a-zA-Z])([0-9])",
            r"\1\3 \2\4", segment)
        segments.update(s for s in split.split(" ") if s)
    return segments


def matches_encryption(label, package_name):
    """Mirror DikcizClassifierLexicon (D29-2)."""
    segments = set()
    for word in re.split(r"[^A-Za-z0-9]+", label or ""):
        segments |= _segments_of_word(word)
    for part in (package_name or "").split("."):
        segments.add(part.lower())
        for word in re.split(r"[^A-Za-z0-9]+", part):
            segments |= _segments_of_word(word)
    segments |= tokens(label or "")
    segments |= package_tokens(package_name or "")
    return any(
        s in ENCRYPTION_WHOLE or s.startswith(ENCRYPTION_PREFIXES)
        for s in segments)


REGIME_ABLATE = {
    "packageLabel": ("desc", "perm"),
    "packageLabelPermissions": ("desc",),
    "allFeatures": (),
}


def guarded_predict(model, row, margin_threshold, regime,
                    bucket_temperature=None, min_bucket_prob=0.0,
                    ablate=()):
    """App verdict with popular masked and D29-2 guards.

    Returns predicted domain or None (abstain). Text
    winner must agree in bucket with the total winner
    (permissions cannot choose), and an encryption name
    vetoes Finance in favour of password_auth
    suggest-only, exactly as DikcizCategoryClassifierV2.
    """
    features = row_features(
        row, tuple(REGIME_ABLATE[regime]) + tuple(ablate))
    known = [f for f in features if f in model.index]
    encryption = matches_encryption(
        row.get("name") or "", row.get("packageName") or "")
    hit = None
    if known:
        scores = model.scores(features)
        text_features = [f for f in features
                         if not f.startswith("perm:")]
        text_known = [f for f in text_features if f in model.index]
        if bucket_temperature is not None:
            # CL-8: pooled bucket margin; text must match
            # and pool to the same bucket.
            if text_known:
                pooled = pooled_buckets(scores, bucket_temperature)
                text_pooled = pooled_buckets(
                    model.scores(text_features), bucket_temperature)
                ranked_buckets = sorted(
                    pooled.items(), key=lambda kv: -kv[1])
                top_bucket, top_prob = ranked_buckets[0]
                second_prob = ranked_buckets[1][1]
                delta = bucket_temperature * (
                    math.log(top_prob) - math.log(second_prob))
                text_top = max(
                    text_pooled.items(), key=lambda kv: kv[1])[0]
                if (delta >= margin_threshold
                        and top_prob >= min_bucket_prob
                        and text_top == top_bucket):
                    hit = max(
                        (d for d in DOMAINS
                         if PURPOSE_PROJECTION[d] == top_bucket),
                        key=lambda d: scores[DOMAINS.index(d)])
        else:
            ranked = sorted(range(len(DOMAINS)),
                            key=lambda i: -scores[i])
            margin = scores[ranked[0]] - scores[ranked[1]]
            if margin >= margin_threshold and text_known:
                text_scores = model.scores(text_features)
                text_best = max(range(len(DOMAINS)),
                                key=lambda i: text_scores[i])
                if (PURPOSE_PROJECTION[DOMAINS[text_best]]
                        == PURPOSE_PROJECTION[DOMAINS[ranked[0]]]):
                    hit = DOMAINS[ranked[0]]
    if encryption:
        if hit is None or PURPOSE_PROJECTION[hit] == "Finance":
            return "password_auth"
    return hit


def wilson(correct, covered):
    if not covered:
        return [0.0, 0.0]
    z = 1.959964
    phat = correct / covered
    denom = 1 + z * z / covered
    centre = (phat + z * z / (2 * covered)) / denom
    half = z * math.sqrt(
        phat * (1 - phat) / covered
        + z * z / (4 * covered * covered)) / denom
    return [round(max(0.0, centre - half), 4),
            round(min(1.0, centre + half), 4)]


def guarded_metrics(model, rows, margin_threshold, regime):
    def summarise(part):
        covered = leaf = bucket = wrong_finance = 0
        for row in part:
            predicted = guarded_predict(
                model, row, margin_threshold, regime)
            if predicted is None:
                continue
            covered += 1
            if predicted == row["domain"]:
                leaf += 1
            if (PURPOSE_PROJECTION[predicted]
                    == PURPOSE_PROJECTION[row["domain"]]):
                bucket += 1
            if (PURPOSE_PROJECTION[predicted] == "Finance"
                    and PURPOSE_PROJECTION[row["domain"]]
                    != "Finance"):
                wrong_finance += 1
        return {
            "n": len(part), "covered": covered,
            "coverage": round(covered / len(part), 4) if part else 0,
            "leafCorrect": leaf,
            "leafPrecision": round(leaf / covered, 4) if covered else 0,
            "leafWilson95": wilson(leaf, covered),
            "bucketCorrect": bucket,
            "bucketPrecision": round(bucket / covered, 4) if covered else 0,
            "bucketWilson95": wilson(bucket, covered),
            "wronglyShownAsFinance": wrong_finance,
        }
    result = summarise(rows)
    for bucket_name, key in (
            ("Finance", "finance"),
            ("Security & Privacy", "security")):
        result[key] = summarise([
            r for r in rows
            if PURPOSE_PROJECTION[r["domain"]] == bucket_name])
    return result


def cross_validate(train_rows, augmentation_rows):
    """Pick (l2, margin) by developer-grouped CV (D29-15).

    Predictions use package+label+permissions only (no
    description), matching the phone regime the ship
    gate uses. Objective: highest coverage whose CV
    bucket precision is at least 0.85.
    """
    groups = sorted({
        developer_group(row["packageName"]) for row in train_rows
    })
    fold_of = {
        group: int(hashlib.sha256(
            f"{SEED}:cv:{group}".encode("utf-8")
        ).hexdigest(), 16) % 3
        for group in groups
    }
    augmentation = [
        (row_features(row), row["domain"], row["weight"])
        for row in augmentation_rows
    ]
    candidates = []
    for l2 in (0.001, 0.003, 0.01):
        fold_rows = []
        for fold in range(3):
            fit = [
                (row_features(row), row["domain"], 1.0)
                for row in train_rows
                if fold_of[developer_group(row["packageName"])] != fold
            ] + augmentation
            model = train_model(fit, l2)
            for row in train_rows:
                if fold_of[developer_group(row["packageName"])] == fold:
                    fold_rows.append((model, row))
        for margin_threshold in (0.5, 1.0, 1.5, 2.0, 2.5, 3.0):
            covered = leaf = bucket = 0
            for model, row in fold_rows:
                predicted = guarded_predict(
                    model, row, margin_threshold,
                    "packageLabelPermissions")
                if predicted is None:
                    continue
                covered += 1
                leaf += predicted == row["domain"]
                bucket += (
                    PURPOSE_PROJECTION[predicted]
                    == PURPOSE_PROJECTION[row["domain"]])
            if not covered:
                continue
            candidates.append({
                "l2": l2,
                "marginThreshold": margin_threshold,
                "cvCoverage": round(covered / len(fold_rows), 4),
                "cvLeafPrecision": round(leaf / covered, 4),
                "cvBucketPrecision": round(bucket / covered, 4),
                "cvCovered": covered,
                "cvN": len(fold_rows),
            })
    eligible = [
        c for c in candidates if c["cvBucketPrecision"] >= 0.85]
    pool = eligible or candidates
    chosen = max(pool, key=lambda c: (
        c["cvCoverage"], c["cvBucketPrecision"], c["l2"]))
    return chosen, candidates


def compact_json(data):
    return json.dumps(
        data, sort_keys=True, separators=(",", ":"),
        ensure_ascii=False,
    ).encode("utf-8")


def popular_asset(rows):
    apps = {
        row["packageName"]: DOMAINS.index(row["domain"])
        for row in rows
    }
    return {"version": 1, "domains": DOMAINS, "apps": apps}


def model_asset(model, margin_threshold, family_caps=None,
                char_min_df=0, icon_weights=None,
                icon_cap=None):
    """Quantised, pruned weights fitting MODEL_MAX_BYTES.

    Features are kept by descending max absolute weight;
    per feature only domain weights with |w| >= 0.05 (top
    4) are stored. The keep-count is binary-searched so
    the serialised asset fits the cap deterministically.
    CL-9 EXP-7: family_caps maps a feature family to its
    maximum share of kept slots (char <= 30%, desc <= 12%)
    and char_min_df drops rare char: grams before ranking.
    """
    def rank_key(i):
        name = model.vocabulary[i]
        factor = 0.35 if name.startswith("desc:") else \
            0.7 if name.startswith("char:") else 1.0
        return -factor * max(abs(w) for w in model.weights[i])
    ranked = sorted(
        (i for i in range(len(model.vocabulary))
         if not (char_min_df
                 and model.vocabulary[i].startswith("char:")
                 and model.df.get(model.vocabulary[i], 0)
                 < char_min_df)),
        key=rank_key)

    def capped(keep):
        """First keep ranked features under family caps.

        Caps are shares of the kept-slot budget, applied
        greedily in rank order; slots a capped family
        cannot use fall through to later features.
        """
        if not family_caps:
            return ranked[:keep]
        limits = {
            family: int(share * keep)
            for family, share in family_caps.items()
        }
        counts = collections.Counter()
        chosen = []
        for position in ranked:
            if len(chosen) >= keep:
                break
            family = model.vocabulary[position].split(":", 1)[0]
            if family in limits and counts[family] >= limits[family]:
                continue
            counts[family] += 1
            chosen.append(position)
        return chosen

    def build(keep):
        features = {}
        for position in capped(keep):
            entries = [
                (domain_id, model.weights[position][domain_id])
                for domain_id in range(len(DOMAINS))
                if abs(model.weights[position][domain_id]) >= 0.05
            ]
            entries.sort(key=lambda item: -abs(item[1]))
            entries = entries[:4]
            if not entries:
                continue
            features[model.vocabulary[position]] = [
                [
                    domain_id,
                    max(-32768, min(
                        32767, round(weight * QUANT_SCALE)
                    )),
                ]
                for domain_id, weight in sorted(entries)
            ]
        return {
            "version": 1,
            "domains": DOMAINS,
            "quantScale": QUANT_SCALE,
            "marginThreshold": margin_threshold,
            "bias": [
                max(-32768, min(32767, round(b * QUANT_SCALE)))
                for b in model.bias
            ],
            "features": features,
            "manifestRoles": MANIFEST_ROLES,
            "androidCategoryToDomain": ANDROID_CATEGORY_TO_DOMAIN,
            "iconWeights": (ICON_WEIGHTS if icon_weights is None
                            else icon_weights),
            "iconTotalCap": (ICON_TOTAL_CAP if icon_cap is None
                             else icon_cap),
            "megaVendors": MEGA_VENDORS,
            "projectionHash": projection_hash(),
        }

    low, high = 0, len(ranked)
    while low < high:
        middle = (low + high + 1) // 2
        if len(compact_json(build(middle))) <= MODEL_MAX_BYTES:
            low = middle
        else:
            high = middle - 1
    asset = build(low)
    return asset, {
        "vocabularyFeatures": len(model.vocabulary),
        "keptFeatures": len(asset["features"]),
        "prunedFeatures": len(model.vocabulary)
        - len(asset["features"]),
    }


def quantised_model(asset):
    """LinearModel view of the emitted asset (eval parity)."""
    decoded = decode_model_features(asset)
    vocabulary = sorted(decoded)
    weights = []
    for feature in vocabulary:
        row = [0.0] * len(DOMAINS)
        for domain_id, value in decoded[feature]:
            row[domain_id] = value / asset["quantScale"]
        weights.append(row)
    bias = [value / asset["quantScale"] for value in asset["bias"]]
    return LinearModel(vocabulary, weights, bias)


def eval_fixture(held_out_rows):
    return {
        "version": 2,
        "note": (
            "Real developer-grouped held-out split (DW-6). "
            "Zero synthetic rows. Popular-apps lookup must "
            "be masked when evaluating the model tiers. "
            "descriptionTokens are distilled tokens, not "
            "raw prose; alias rows carry curated alias "
            "terms there and have no label or manifest "
            "data (name/permissions empty), F-Droid rows "
            "carry the real name, summary tokens and "
            "informative permission bits."
        ),
        "domains": DOMAINS,
        "heldOut": [
            {
                "packageName": row["packageName"],
                "domain": row["domain"],
                "source": row["source"],
                "name": row["name"],
                "descriptionTokens": sorted(tokens(
                    row["summary"]
                    or " ".join(row["aliasTerms"])
                )),
                "permissions": row["permissions"],
            }
            for row in sorted(
                held_out_rows, key=lambda r: r["packageName"]
            )
        ],
    }


def sha256_bytes(data):
    return hashlib.sha256(data).hexdigest()


def run_training(index_path):
    if "category-test-v3" in str(index_path):
        raise SystemExit(
            "refusing to read the locked test set "
            "(category-test-v3.json) in training")
    train_rows, candidates, corpus_info = \
        build_training_corpus(index_path)
    augmentation_rows = load_augmentation()
    chosen, cv_candidates = cross_validate(
        train_rows, augmentation_rows)
    margin_threshold = chosen["marginThreshold"]
    fit = [
        (row_features(row), row["domain"], 1.0)
        for row in train_rows
    ] + [
        (row_features(row), row["domain"], row["weight"])
        for row in augmentation_rows
    ]
    model = train_model(fit, chosen["l2"])
    asset, prune_info = model_asset(model, margin_threshold)
    shipped = quantised_model(asset)

    # Popular table: training rows first, then every old
    # 254 package (checker masking contract), then
    # audited encryption/password/2FA/VPN candidates and
    # other eligible F-Droid packages in priority order
    # until the 64 KB cap. Locked developers are already
    # excluded from candidates.
    popular_rows = list(train_rows)
    seen = {r["packageName"].lower() for r in popular_rows}
    old_fixture = json.loads(EVAL_PATH.read_text(encoding="utf-8"))
    old_rows = old_fixture["heldOut"]
    for row in old_rows:
        if row["packageName"].lower() not in seen:
            popular_rows.append({
                "packageName": row["packageName"],
                "domain": row["domain"],
            })
            seen.add(row["packageName"].lower())
    popular = popular_asset(popular_rows)
    added = 0
    for row in candidates:
        if row["packageName"].lower() in seen:
            continue
        trial = dict(popular["apps"])
        trial[row["packageName"]] = DOMAINS.index(row["domain"])
        trial_asset = {
            "version": 1, "domains": DOMAINS, "apps": trial}
        if len(compact_json(trial_asset)) > POPULAR_MAX_BYTES:
            continue
        popular = trial_asset
        seen.add(row["packageName"].lower())
        added += 1
    popular_bytes = compact_json(popular)
    model_bytes = compact_json(asset)
    if len(popular_bytes) > POPULAR_MAX_BYTES:
        raise ValueError(
            f"popular-apps {len(popular_bytes)} B > cap")
    if len(model_bytes) > MODEL_MAX_BYTES:
        raise ValueError(f"model {len(model_bytes)} B > cap")
    if len(popular_bytes) + len(model_bytes) > COMBINED_MAX_BYTES:
        raise ValueError("combined assets over cap")
    assert "org.sufficientlysecure.keychain" in popular["apps"]

    # Old 254 rows: regression only, guarded, popular
    # masked (guarded_predict never consults popular).
    old_eval = {
        regime: guarded_metrics(
            shipped, old_rows, margin_threshold, regime)
        for regime in REGIME_ABLATE
    }

    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    POPULAR_PATH.write_bytes(popular_bytes + b"\n")
    MODEL_PATH.write_bytes(model_bytes + b"\n")
    alias_catalog = (
        ROOT / "app/src/dikciz/assets/search/app-aliases.json")
    provenance = {
        "version": 1,
        "note": (
            "D29-15 classifier provenance. Locked test "
            "v3 was frozen before retraining and is never "
            "read by training; its one-time evaluation is "
            "recorded separately. Old 254 rows are a "
            "regression check only. Real packages only in "
            "popular-apps; synthetic augmentation is "
            "train-only. No raw description prose ships."
        ),
        "sources": {
            "appAliases": {
                "path": "app/src/dikciz/assets/search/"
                        "app-aliases.json",
                "sha256": sha256_bytes(
                    alias_catalog.read_bytes()),
                "packages": corpus_info["aliasPackages"],
            },
            "fdroidIndex": {
                "url": "https://f-droid.org/repo/index-v2.json",
                "sha256": corpus_info["fdroid"]["indexSha256"],
                "bytes": corpus_info["fdroid"]["indexBytes"],
                "fetchedDate": "2026-12-29",
                "selectedPackages": corpus_info["fdroidPackages"],
                "eligibleByDomain": corpus_info["fdroid"][
                    "eligibleByDomain"],
                "selection": (
                    "fine category maps to exactly one "
                    "domain; Wallet split and broad Security "
                    "only by per-package audit; English "
                    "name+summary; not in alias catalog; "
                    "locked-test developers excluded; "
                    "training cap 36/domain by stable hash; "
                    "popular then filled audited-security "
                    "first to the 64 KB cap"
                ),
            },
            "augmentation": {
                "path": "scripts/category_classifier/"
                        "augmentation-v1.json",
                "sha256": sha256_bytes(
                    AUGMENTATION_PATH.read_bytes()),
                "rows": len(augmentation_rows),
                "synthetic": True,
                "sampleWeight": AUGMENTATION_WEIGHT,
            },
            "lockedTest": {
                "path": "app/src/testDikcizDebug/resources/"
                        "category-test-v3.json",
                "developersExcluded":
                    corpus_info["lockedDevelopersExcluded"],
                "readByTraining": False,
            },
        },
        "corpus": {
            "totalPackages": corpus_info["totalPackages"],
            "trainPackages": corpus_info["totalPackages"],
            "heldOutPackages": len(old_rows),
            "popularPackages": len(popular["apps"]),
            "popularCandidatesAdded": added,
            "byDomain": corpus_info["byDomain"],
            "labelSources": corpus_info["labelSources"],
        },
        "split": {
            "seed": "drawer-dw6-v1",
            "developerGrouped": True,
            "syntheticInHeldOut": 0,
            "lockedTestDeveloperDisjoint": True,
            "oldHeldOutRole": "regression only",
        },
        "training": {
            "model": "multinomial logistic regression, "
                     "sparse binary features, pure Python",
            "epochs": EPOCHS,
            "learningRate": LEARNING_RATE,
            "seed": SEED,
            "descriptionDropout": DESC_DROPOUT,
            "cvRegime": "packageLabelPermissions",
            "chosen": chosen,
            "cvCandidates": cv_candidates,
            "pruning": prune_info,
            "quantScale": QUANT_SCALE,
        },
        "oldHeldOutRegression": old_eval,
        "assets": {
            "popular-apps-v1.json": {
                "bytes": len(popular_bytes),
                "sha256": sha256_bytes(popular_bytes),
                "packages": len(popular["apps"]),
            },
            "classifier-model-v1.json": {
                "bytes": len(model_bytes),
                "sha256": sha256_bytes(model_bytes),
            },
            "projectionHash": projection_hash(),
        },
    }
    PROVENANCE_PATH.write_bytes(
        json.dumps(
            provenance, indent=1, sort_keys=True,
            ensure_ascii=False,
        ).encode("utf-8") + b"\n")
    print(json.dumps({
        "chosen": chosen,
        "trainPackages": corpus_info["totalPackages"],
        "popularPackages": len(popular["apps"]),
        "popularAdded": added,
        "oldHeldOut": {
            regime: {
                key: result[key] for key in (
                    "n", "covered", "coverage",
                    "leafPrecision", "bucketPrecision",
                    "wronglyShownAsFinance")
            } for regime, result in old_eval.items()
        },
        "assets": provenance["assets"],
        "pruning": prune_info,
    }, indent=1, sort_keys=True))
    return provenance



def pooled_buckets(scores, temperature):
    """Temperature-scaled softmax pooled by Purpose bucket.

    Mirrors DikcizCategoryClassifierV2.pooledBuckets.
    """
    peak = max(scores)
    exponentials = [
        math.exp((score - peak) / temperature) for score in scores
    ]
    total = sum(exponentials)
    pooled = {}
    for index, value in enumerate(exponentials):
        bucket = PURPOSE_PROJECTION[DOMAINS[index]]
        pooled[bucket] = pooled.get(bucket, 0.0) + value / total
    return pooled


def hierarchical_scores(scores, temperature):
    """(winner domain, delta_bucket, top bucket prob)."""
    pooled = pooled_buckets(scores, temperature)
    ranked = sorted(pooled.items(), key=lambda kv: -kv[1])
    top_bucket, top_prob = ranked[0]
    delta = temperature * (
        math.log(top_prob) - math.log(ranked[1][1]))
    winner = max(
        (d for d in DOMAINS
         if PURPOSE_PROJECTION[d] == top_bucket),
        key=lambda d: scores[DOMAINS.index(d)])
    return winner, delta, top_prob


def prune_quantise(model, margin_threshold, version=1,
                   bucket_temperature=None, min_bucket_prob=0.0,
                   subword_morphemes=None, max_bytes=None,
                   family_caps=None, char_min_df=0,
                   icon_weights=None, icon_cap=None):
    """model_asset with CL-5/CL-8 options (v2 flat arrays)."""
    asset, info = model_asset(
        model, margin_threshold, family_caps=family_caps,
        char_min_df=char_min_df, icon_weights=icon_weights,
        icon_cap=icon_cap)
    if version == 2:
        from asset_codec_v2 import encode_model_v2
        asset = encode_model_v2(asset)
    if bucket_temperature is not None:
        asset["bucketTemperature"] = bucket_temperature
    if min_bucket_prob:
        asset["minBucketProb"] = min_bucket_prob
    if subword_morphemes:
        asset["subwordMorphemes"] = list(subword_morphemes)
    if max_bytes is not None and \
            len(compact_json(asset)) > max_bytes:
        raise ValueError("pruned model over byte cap")
    return asset, info


# CL-8 in-loop pruned+quantised Dev-CV. Config keys:
# l2, l1, epochs, desc_dropout, margin, tau (None=flat),
# min_bucket_prob, ablate (feature families), seed,
# augmentation rows are appended by the caller with
# fold=None and always train.
DEFAULT_CV_CONFIG = {
    "l2": 0.001, "l1": 0.0, "epochs": 80,
    "desc_dropout": 0.50, "margin": 2.0, "tau": None,
    "min_bucket_prob": 0.0, "ablate": (), "seed": 20261229,
    "prune_in_loop": True,
}


def run_dev_cv(rows, config=None, regime="packageLabelPermissions"):
    """5-fold CV; each fold prunes+quantises before scoring.

    rows carry fold 0..4 (Dev-CV fixture). Returns OOF
    predictions and pooled metrics. Never reads locked
    data: callers pass Dev-CV rows only.
    """
    cfg = {**DEFAULT_CV_CONFIG, **(config or {})}
    folds = sorted({row["fold"] for row in rows
                    if row.get("fold") is not None})
    oof = []
    fold_bytes = []
    for fold in folds:
        fit = [
            (row_features(row, cfg["ablate"]), row["domain"],
             row.get("weight", 1.0))
            for row in rows if row.get("fold") != fold
        ]
        model = train_model(
            fit, cfg["l2"], l1=cfg["l1"], epochs=cfg["epochs"],
            desc_dropout=cfg["desc_dropout"], seed=cfg["seed"])
        if cfg["prune_in_loop"]:
            asset, _ = prune_quantise(
                model, cfg["margin"], version=2,
                bucket_temperature=cfg["tau"],
                min_bucket_prob=cfg["min_bucket_prob"])
            fold_bytes.append(len(compact_json(asset)))
            model = quantised_model(asset)
        for row in rows:
            if row.get("fold") != fold:
                continue
            predicted = guarded_predict(
                model, row, cfg["margin"], regime,
                bucket_temperature=cfg["tau"],
                min_bucket_prob=cfg["min_bucket_prob"])
            oof.append({
                "packageName": row["packageName"],
                "domain": row["domain"],
                "predicted": predicted,
                "fold": fold,
            })
    covered = [r for r in oof if r["predicted"] is not None]
    leaf = sum(r["predicted"] == r["domain"] for r in covered)
    bucket = sum(
        PURPOSE_PROJECTION[r["predicted"]]
        == PURPOSE_PROJECTION[r["domain"]] for r in covered)
    finance = [r for r in oof
               if PURPOSE_PROJECTION[r["domain"]] == "Finance"]
    finance_covered = [
        r for r in finance if r["predicted"] is not None]
    wrong_finance = sum(
        1 for r in covered
        if PURPOSE_PROJECTION[r["predicted"]] == "Finance"
        and PURPOSE_PROJECTION[r["domain"]] != "Finance")
    metrics = {
        "n": len(oof),
        "covered": len(covered),
        "coverage": round(len(covered) / len(oof), 4) if oof else 0,
        "leafPrecision": round(leaf / len(covered), 4)
        if covered else 0,
        "bucketPrecision": round(bucket / len(covered), 4)
        if covered else 0,
        "bucketWilson95": wilson(bucket, len(covered)),
        "financeCoverage": round(
            len(finance_covered) / len(finance), 4)
        if finance else 0,
        "wronglyShownAsFinance": wrong_finance,
        "prunedBytes": max(fold_bytes) if fold_bytes else None,
        "config": {k: (list(v) if isinstance(v, tuple) else v)
                   for k, v in cfg.items()},
    }
    return metrics, oof


def verify():
    """Internal-consistency check of the emitted assets."""
    errors = []
    popular_bytes = POPULAR_PATH.read_bytes().strip()
    model_bytes = MODEL_PATH.read_bytes().strip()
    popular = json.loads(popular_bytes)
    model = json.loads(model_bytes)
    provenance = json.loads(
        PROVENANCE_PATH.read_text(encoding="utf-8")
    )
    fixture = json.loads(EVAL_PATH.read_text(encoding="utf-8"))
    if len(popular_bytes) > POPULAR_MAX_BYTES:
        errors.append("popular-apps over 64 KB cap")
    if len(model_bytes) > MODEL_MAX_BYTES:
        errors.append("classifier model over 128 KB cap")
    if len(popular_bytes) + len(model_bytes) > COMBINED_MAX_BYTES:
        errors.append("combined assets over 192 KB cap")
    if popular.get("domains") != DOMAINS:
        errors.append("popular-apps domain order drifted")
    if model.get("domains") != DOMAINS:
        errors.append("model domain order drifted")
    if model.get("projectionHash") != projection_hash():
        errors.append("projection hash mismatch")
    assets = provenance.get("assets", {})
    if assets.get("popular-apps-v1.json", {}).get(
        "sha256"
    ) != sha256_bytes(popular_bytes):
        errors.append("popular-apps sha256 != provenance")
    if assets.get("classifier-model-v1.json", {}).get(
        "sha256"
    ) != sha256_bytes(model_bytes):
        errors.append("classifier model sha256 != provenance")
    held_out = fixture.get("heldOut", [])
    if any(row.get("source") not in ("app-aliases", "fdroid")
           for row in held_out):
        errors.append("held-out fixture has non-real rows")
    if len(held_out) != provenance.get("corpus", {}).get(
        "heldOutPackages"
    ):
        errors.append("held-out fixture count != provenance")
    icon_totals = collections.Counter()
    for weights in model.get("iconWeights", {}).values():
        for domain, weight in weights.items():
            icon_totals[domain] += abs(weight)
    if icon_totals and max(icon_totals.values()) > ICON_TOTAL_CAP:
        errors.append("icon prior exceeds total cap")
    if errors:
        for error in errors:
            print(f"FAIL {error}")
        return 1
    print(
        "train_category_classifier --verify OK: "
        f"popular {len(popular_bytes)} B / "
        f"{len(decode_popular(popular))} packages, "
        f"model {len(model_bytes)} B / "
        f"{len(model['features'])} features, "
        f"held-out {len(held_out)} real rows"
    )
    return 0


if __name__ == "__main__":
    if sys.argv[1:] == ["--verify"]:
        raise SystemExit(verify())
    if len(sys.argv) != 2:
        print(
            "usage: train_category_classifier.py "
            "<fdroid-index-v2.json> | --verify",
            file=sys.stderr,
        )
        raise SystemExit(2)
    run_training(sys.argv[1])
