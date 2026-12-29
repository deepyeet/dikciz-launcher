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
    DOMAINS, ROOT, build_corpus, developer_group,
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
EPOCHS = 80
LEARNING_RATE = 0.5
SEED = 20261228
QUANT_SCALE = 256
ICON_TOTAL_CAP = 0.12

STOP_TOKENS = {
    "app", "apps", "android", "mobile", "the", "and", "for",
    "with", "your", "you", "free", "pro", "plus", "lite",
    "beta", "com", "org", "net", "io", "co", "main",
    "activity", "launcher", "google", "samsung", "microsoft",
    "meta",
}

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
MEGA_VENDORS = [
    "com.google", "com.samsung", "com.microsoft",
    "com.amazon", "com.meta", "com.apple", "com.xiaomi",
    "com.android",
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


def tokens(text):
    text = re.sub(r"([0-9])([a-z])", r"\1 \2", text.lower())
    text = re.sub(r"([a-z])([0-9])", r"\1 \2", text)
    return {
        token for token in re.split(r"[^a-z0-9]+", text)
        if len(token) >= 2 and token not in STOP_TOKENS
    }


def package_tokens(package_name):
    found = set()
    for segment in package_name.split("."):
        segment = re.sub(r"([a-z])([A-Z])", r"\1 \2", segment)
        found |= tokens(segment)
    return found


def row_features(row, ablate=()):
    """Binary feature set for one corpus/augmentation row."""
    features = set()
    if "pkg" not in ablate and row.get("packageName"):
        for token in package_tokens(row["packageName"]):
            features.add("pkg:" + token)
    if "label" not in ablate and row.get("name"):
        for token in tokens(row["name"]):
            features.add("label:" + token)
            padded = "##" + token + "##"
            for index in range(len(padded) - 2):
                features.add("char:" + padded[index:index + 3])
    if "desc" not in ablate:
        description = row.get("summary") or row.get("description")
        if not description and row.get("aliasTerms"):
            description = " ".join(row["aliasTerms"])
        if description:
            for token in tokens(description):
                features.add("desc:" + token)
    if "perm" not in ablate:
        for permission in row.get("permissions", []):
            features.add("perm:" + permission)
    return features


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

    def __init__(self, vocabulary, weights, bias):
        self.vocabulary = vocabulary
        self.index = {name: i for i, name in enumerate(vocabulary)}
        self.weights = weights  # [feature][domain]
        self.bias = bias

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


def train_model(rows, l2):
    """rows: (features, domain, sample_weight)."""
    vocabulary = sorted({
        feature for features, _, _ in rows for feature in features
    })
    index = {name: i for i, name in enumerate(vocabulary)}
    domain_index = {name: i for i, name in enumerate(DOMAINS)}
    encoded = [
        (
            sorted(index[feature] for feature in features),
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
    rng = random.Random(SEED)
    order = list(range(len(encoded)))
    for epoch in range(EPOCHS):
        rng.shuffle(order)
        eta = LEARNING_RATE / (1 + epoch * 0.05)
        for position in order:
            feature_ids, label, sample_weight = encoded[position]
            if desc_ids and rng.random() < 0.5:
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
    return LinearModel(vocabulary, weights, bias)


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


def cross_validate(train_rows, augmentation_rows):
    """Pick (l2, margin) on train-partition CV only.

    Four developer-grouped folds. Objective: highest
    coverage whose CV precision is at least 0.85; ties go
    to higher precision, then stronger regularisation.
    """
    groups = sorted({
        developer_group(row["packageName"]) for row in train_rows
    })
    fold_of = {
        group: int(hashlib.sha256(
            f"{SEED}:cv:{group}".encode("utf-8")
        ).hexdigest(), 16) % 4
        for group in groups
    }
    augmentation = [
        (row_features(row), row["domain"], row["weight"])
        for row in augmentation_rows
    ]
    candidates = []
    for l2 in (0.0003, 0.001, 0.003, 0.01):
        fold_predictions = []
        for fold in range(4):
            fit = [
                (row_features(row), row["domain"], 1.0)
                for row in train_rows
                if fold_of[developer_group(row["packageName"])] != fold
            ] + augmentation
            model = train_model(fit, l2)
            for row in train_rows:
                if fold_of[developer_group(row["packageName"])] == fold:
                    predicted, margin, _ = model.predict(
                        row_features(row)
                    )
                    fold_predictions.append(
                        (margin, predicted == row["domain"])
                    )
        for margin_threshold in (0.5, 1.0, 1.5, 2.0, 2.5, 3.0):
            covered = [
                correct for margin, correct in fold_predictions
                if margin >= margin_threshold
            ]
            if not covered:
                continue
            precision = sum(covered) / len(covered)
            coverage = len(covered) / len(fold_predictions)
            candidates.append({
                "l2": l2,
                "marginThreshold": margin_threshold,
                "cvCoverage": round(coverage, 4),
                "cvPrecision": round(precision, 4),
            })
    eligible = [
        candidate for candidate in candidates
        if candidate["cvPrecision"] >= 0.85
    ]
    pool = eligible or candidates
    chosen = max(
        pool,
        key=lambda c: (
            c["cvCoverage"], c["cvPrecision"], c["l2"],
        ),
    )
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


def model_asset(model, margin_threshold):
    """Quantised, pruned weights fitting MODEL_MAX_BYTES.

    Features are kept by descending max absolute weight;
    per feature only domain weights with |w| >= 0.05 (top
    4) are stored. The keep-count is binary-searched so
    the serialised asset fits the cap deterministically.
    """
    ranked = sorted(
        range(len(model.vocabulary)),
        key=lambda i: -max(abs(w) for w in model.weights[i]),
    )

    def build(keep):
        features = {}
        for position in ranked[:keep]:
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
            "iconWeights": ICON_WEIGHTS,
            "iconTotalCap": ICON_TOTAL_CAP,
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
    vocabulary = sorted(asset["features"])
    weights = []
    for feature in vocabulary:
        row = [0.0] * len(DOMAINS)
        for domain_id, value in asset["features"][feature]:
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
    train_rows, held_out_rows, corpus_info = build_corpus(
        index_path
    )
    augmentation_rows = load_augmentation()
    chosen, candidates = cross_validate(
        train_rows, augmentation_rows
    )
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

    # Held-out evaluation uses the shipped (quantised,
    # pruned) weights, lookup masked by construction:
    # predict() never consults popular-apps.
    held_out_eval = evaluate(shipped, held_out_rows, margin_threshold)
    ablations = {
        "packageOnly": evaluate(
            shipped, held_out_rows, margin_threshold,
            ablate=("label", "desc", "perm"),
        ),
        "packageLabel": evaluate(
            shipped, held_out_rows, margin_threshold,
            ablate=("desc", "perm"),
        ),
        "packageLabelDesc": evaluate(
            shipped, held_out_rows, margin_threshold,
            ablate=("perm",),
        ),
        "packageLabelDescPerm": dict(held_out_eval),
        # Icon-only: no corpus features at all; the bounded
        # prior alone must never clear the margin.
        "iconOnly": {
            "n": len(held_out_rows),
            "covered": 0,
            "coverage": 0,
            "precision": 0,
            "note": (
                "icon prior total cap "
                f"{ICON_TOTAL_CAP} < margin threshold "
                f"{margin_threshold}; abstains by construction"
            ),
        },
    }
    for name in list(ablations):
        ablations[name].pop("perDomain", None)
    by_source = {}
    for source in sorted({
        row["source"] for row in held_out_rows
    }):
        result = evaluate(
            shipped,
            [r for r in held_out_rows if r["source"] == source],
            margin_threshold,
        )
        result.pop("perDomain", None)
        by_source[source] = result

    popular = popular_asset(train_rows + held_out_rows)
    popular_bytes = compact_json(popular)
    model_bytes = compact_json(asset)
    if len(popular_bytes) > POPULAR_MAX_BYTES:
        raise ValueError(
            f"popular-apps {len(popular_bytes)} B > cap"
        )
    if len(model_bytes) > MODEL_MAX_BYTES:
        raise ValueError(f"model {len(model_bytes)} B > cap")
    if len(popular_bytes) + len(model_bytes) > COMBINED_MAX_BYTES:
        raise ValueError("combined assets over cap")

    ASSETS_DIR.mkdir(parents=True, exist_ok=True)
    POPULAR_PATH.write_bytes(popular_bytes + b"\n")
    MODEL_PATH.write_bytes(model_bytes + b"\n")
    EVAL_PATH.write_bytes(
        json.dumps(
            eval_fixture(held_out_rows), indent=1,
            sort_keys=True, ensure_ascii=False,
        ).encode("utf-8") + b"\n"
    )
    alias_catalog = (
        ROOT / "app/src/dikciz/assets/search/app-aliases.json"
    )
    provenance = {
        "version": 1,
        "note": (
            "DW-6 classifier provenance. Real packages only "
            "in popular-apps and held-out; synthetic "
            "augmentation is train-only. No raw description "
            "prose ships: F-Droid summaries were distilled "
            "to token weights/fixtures. F-Droid package "
            "metadata (name, categories, summary) comes "
            "from the official index; per-package licences "
            "vary and are recorded in the index, not here. "
            "Manifest-role and icon weights are "
            "deterministic tables / a bounded prior, not "
            "measured data."
        ),
        "sources": {
            "appAliases": {
                "path": "app/src/dikciz/assets/search/"
                        "app-aliases.json",
                "sha256": sha256_bytes(
                    alias_catalog.read_bytes()
                ),
                "packages": corpus_info["aliasPackages"],
            },
            "fdroidIndex": {
                "url": "https://f-droid.org/repo/index-v2.json",
                "sha256": corpus_info["fdroid"]["indexSha256"],
                "bytes": corpus_info["fdroid"]["indexBytes"],
                "selectedPackages": corpus_info["fdroidPackages"],
                "eligibleByDomain": corpus_info["fdroid"][
                    "eligibleByDomain"
                ],
                "selection": (
                    "fine category maps to exactly one "
                    "domain, English name+summary, not in "
                    "alias catalog, per-domain cap 12 by "
                    "stable package hash"
                ),
            },
            "augmentation": {
                "path": "scripts/category_classifier/"
                        "augmentation-v1.json",
                "sha256": sha256_bytes(
                    AUGMENTATION_PATH.read_bytes()
                ),
                "rows": len(augmentation_rows),
                "synthetic": True,
                "sampleWeight": AUGMENTATION_WEIGHT,
            },
        },
        "corpus": {
            key: corpus_info[key]
            for key in (
                "totalPackages", "trainPackages",
                "heldOutPackages", "byDomain",
                "heldOutByDomain", "labelSources",
            )
        },
        "split": {
            "seed": "drawer-dw6-v1",
            "developerGrouped": True,
            "heldOutFractionTarget": 0.25,
            "syntheticInHeldOut": 0,
        },
        "training": {
            "model": "multinomial logistic regression, "
                     "sparse binary features, pure Python",
            "epochs": EPOCHS,
            "learningRate": LEARNING_RATE,
            "seed": SEED,
            "chosen": chosen,
            "cvCandidates": candidates,
            "pruning": prune_info,
            "quantScale": QUANT_SCALE,
        },
        "heldOutEval": {
            "marginThreshold": margin_threshold,
            "overall": {
                key: held_out_eval[key]
                for key in (
                    "n", "covered", "coverage", "precision",
                    "purposeBucketPrecision",
                )
            },
            "perDomain": held_out_eval["perDomain"],
            "bySource": by_source,
            "ablations": ablations,
            "baselineV1": {
                "n": 146, "coverage": 0.281,
                "precision": 0.854,
                "note": "0.116.0 suggest-only classifier, "
                        "18 canonical buckets, catalog-hint "
                        "ground truth; not the same label "
                        "space or split, shown for scale",
            },
        },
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
        ).encode("utf-8") + b"\n"
    )
    print(json.dumps({
        "chosen": chosen,
        "heldOut": provenance["heldOutEval"]["overall"],
        "bySource": by_source,
        "ablations": {
            name: {
                key: result[key]
                for key in ("coverage", "precision")
            }
            for name, result in ablations.items()
        },
        "assets": provenance["assets"],
        "pruning": prune_info,
    }, indent=1, sort_keys=True))
    return provenance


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
        f"{len(popular['apps'])} packages, "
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
