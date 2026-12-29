#!/usr/bin/env python3
"""CL-5 v2 asset codecs (front-coded popular, flat model).

Wire formats, mirrored by DikcizCategoryModelAssets.kt:

- popular v2: {"version":2,"domains":[...],"byDomain":[...]}
  byDomain[i] is a pipe-delimited sorted package list for
  domains[i]; each entry is one base-62 char giving the
  shared prefix length with the previous package in the
  same domain (capped at 61) plus the remaining suffix.
- model v2: same document as v1 except "version":2 and
  each feature value is a flat alternating
  [domainIndex, quantisedWeight, ...] array instead of
  [[domainIndex, weight], ...]. Optional
  bucketTemperature / minBucketProb / subwordMorphemes
  pass through unchanged.

Decoders fail closed (ValueError) on malformed input,
matching the Kotlin require() checks.
"""
import json

PREFIX_ALPHABET = (
    "0123456789abcdefghijklmnopqrstuvwxyz"
    "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
)
MAX_SHARED_PREFIX = len(PREFIX_ALPHABET) - 1


def compact_json(data):
    return json.dumps(
        data, sort_keys=True, separators=(",", ":"),
        ensure_ascii=False,
    ).encode("utf-8")


def _shared_prefix(a, b):
    limit = min(len(a), len(b), MAX_SHARED_PREFIX)
    index = 0
    while index < limit and a[index] == b[index]:
        index += 1
    return index


def encode_popular_v2(apps, domains):
    """apps: {package: domainIndex} -> v2 document."""
    by_domain = [[] for _ in domains]
    for package, index in apps.items():
        if not 0 <= index < len(domains):
            raise ValueError(f"bad domain index {index!r}")
        by_domain[index].append(package)
    encoded = []
    for packages in by_domain:
        packages.sort()
        entries = []
        previous = ""
        for package in packages:
            shared = _shared_prefix(previous, package)
            entries.append(
                PREFIX_ALPHABET[shared] + package[shared:])
            previous = package
        encoded.append("|".join(entries))
    return {"version": 2, "domains": list(domains),
            "byDomain": encoded}


def decode_popular(document):
    """v1 or v2 popular document -> {package: domainIndex}."""
    version = document.get("version")
    domains = document["domains"]
    if version == 1:
        apps = document["apps"]
        for package, index in apps.items():
            if not isinstance(index, int) or \
                    not 0 <= index < len(domains):
                raise ValueError(f"{package}: bad domain index")
        return dict(apps)
    if version != 2:
        raise ValueError(f"popular version {version!r}")
    by_domain = document["byDomain"]
    if len(by_domain) != len(domains):
        raise ValueError("byDomain length != domains")
    apps = {}
    for domain_index, encoded in enumerate(by_domain):
        if not encoded:
            continue
        previous = ""
        for entry in encoded.split("|"):
            if not entry:
                raise ValueError("empty front-coded entry")
            shared = PREFIX_ALPHABET.find(entry[0])
            if shared < 0 or shared > len(previous):
                raise ValueError("front-coded prefix out of range")
            package = previous[:shared] + entry[1:]
            if not package or package <= previous:
                raise ValueError("front-coded order")
            if package in apps:
                raise ValueError(f"duplicate package {package}")
            apps[package] = domain_index
            previous = package
    return apps


def encode_model_v2(model):
    """v1 model document -> v2 (flat feature arrays)."""
    if model.get("version") != 1:
        raise ValueError("encode_model_v2 expects a v1 model")
    result = dict(model)
    result["version"] = 2
    result["features"] = {
        name: [value for pair in entries for value in pair]
        for name, entries in model["features"].items()
    }
    return result


def decode_model_features(document):
    """v1 or v2 model -> {feature: [(domainIndex, weight)]}."""
    version = document.get("version")
    if version not in (1, 2):
        raise ValueError(f"model version {version!r}")
    domains = document["domains"]
    features = {}
    for name, entries in document["features"].items():
        if version == 1:
            pairs = [(pair[0], pair[1]) for pair in entries]
        else:
            if len(entries) % 2:
                raise ValueError(f"{name}: odd flat length")
            pairs = [
                (entries[i], entries[i + 1])
                for i in range(0, len(entries), 2)
            ]
        seen = set()
        for domain_index, weight in pairs:
            if not 0 <= domain_index < len(domains):
                raise ValueError(f"{name}: bad domain index")
            if domain_index in seen:
                raise ValueError(f"{name}: duplicate domain")
            seen.add(domain_index)
            if not isinstance(weight, int) or \
                    not -32768 <= weight <= 32767:
                raise ValueError(f"{name}: weight not int16")
        features[name] = pairs
    return features
