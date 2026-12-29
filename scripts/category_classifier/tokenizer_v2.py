#!/usr/bin/env python3
"""CL-7 tokenizer v2, mirrored by DikcizClassifierTokens.

Feature families: pkg:, pkg_sub: (DP morpheme splitter),
label:, char: (padded 3-grams), cjk: (Han/Kana/Hangul
unigrams+bigrams), desc:, perm:, main_act: (launcher
activity stem). Unicode NFKC + lower-casing; words are
runs of Unicode letters/numbers. ASCII behaviour is
identical to the v1 tokenizer, so shipped-model features
keep matching; new families simply have no weights until
the CL-11 retrain.
"""
import re
import unicodedata

STOP_TOKENS = {
    "app", "apps", "android", "mobile", "the", "and", "for",
    "with", "your", "you", "free", "pro", "plus", "lite",
    "beta", "com", "org", "net", "io", "co", "main",
    "activity", "launcher", "google", "samsung", "microsoft",
    "meta",
}

# Curated domain morphemes for pkg_sub (len >= 4). The
# shipped model may carry its own list in
# subwordMorphemes (CL-11); this default is mirrored in
# DikcizClassifierTokens.DEFAULT_MORPHEMES and parity is
# gated by check-category-model.py.
DEFAULT_MORPHEMES = [
    "account", "alarm", "album", "audio", "auth", "backup",
    "bank", "battery", "bible", "bike", "book", "browser",
    "budget", "calculator", "calendar", "camera",
    "cast", "casts", "chat", "chess", "clock", "cloud",
    "comic", "comics", "compass", "convert", "crypto",
    "currency", "dating", "delivery", "diary", "dict",
    "dictionary", "docs", "document", "download", "drive",
    "editor", "email", "expenses", "files", "finance",
    "fitness", "flash", "flight", "flights", "food",
    "gallery", "game", "games", "grocery", "health",
    "home", "hotel", "hotels", "icon", "image", "invest",
    "keyboard", "launcher", "learn", "library", "mail",
    "manga", "maps", "market", "meet", "message",
    "messages", "messenger", "money", "movie", "movies",
    "music", "news", "notes", "office", "password",
    "payment", "payments", "photo", "photos", "player",
    "pocket", "podcast", "podcasts", "price", "radio",
    "reader", "recipe", "recipes", "record", "recorder",
    "remote", "ride", "rides", "running", "scan",
    "scanner", "school", "search", "security", "shop",
    "shopping", "sleep", "social", "sport", "sports",
    "store", "stream", "taxi", "ticket", "tickets",
    "timer", "todo", "train", "translate", "translator",
    "travel", "video", "videos", "wallet",
    "weather", "workout", "yoga",
]

_DIGIT_LETTER = re.compile(r"([0-9])([a-z])")
_LETTER_DIGIT = re.compile(r"([a-z])([0-9])")
_CAMEL = re.compile(r"([a-z])([A-Z])")
_MAIN_SUFFIXES = (
    "Activity", "Launcher", "Splash", "Alias", "Main", "App",
)


def _is_word_char(char):
    # BMP only, matching Kotlin Char iteration exactly;
    # astral characters act as separators on both sides.
    return ord(char) <= 0xFFFF and \
        unicodedata.category(char)[0] in ("L", "N")


def _words(text):
    words, current = [], []
    for char in text:
        if _is_word_char(char):
            current.append(char)
        elif current:
            words.append("".join(current))
            current = []
    if current:
        words.append("".join(current))
    return words


def tokens(text):
    text = unicodedata.normalize("NFKC", text or "").lower()
    text = _DIGIT_LETTER.sub(r"\1 \2", text)
    text = _LETTER_DIGIT.sub(r"\1 \2", text)
    return {
        word for word in _words(text)
        if len(word) >= 2 and word not in STOP_TOKENS
    }


def package_tokens(package_name):
    found = set()
    for segment in (package_name or "").split("."):
        found |= tokens(_CAMEL.sub(r"\1 \2", segment))
    return found


def _is_cjk(char):
    code = ord(char)
    return (
        0x4E00 <= code <= 0x9FFF
        or 0x3400 <= code <= 0x4DBF
        or 0x3040 <= code <= 0x309F
        or 0x30A0 <= code <= 0x30FF
        or 0xAC00 <= code <= 0xD7A3
    )


def cjk_features(text):
    """Unigrams + bigrams over maximal CJK runs."""
    features = set()
    run = []
    for char in unicodedata.normalize("NFKC", text or "") + " ":
        if _is_cjk(char):
            run.append(char)
            continue
        for index, single in enumerate(run):
            features.add("cjk:" + single)
            if index + 1 < len(run):
                features.add("cjk:" + single + run[index + 1])
        run = []
    return features


def split_morphemes(token, morphemes):
    """DP splitter: maximise morpheme-covered characters.

    Ties break toward fewer morphemes, then the
    lexicographically smallest morpheme sequence, so
    Python and Kotlin agree bit-exactly. A morpheme equal
    to the whole token is not emitted (pkg:/label:
    already carry it).
    """
    if len(token) < 6:
        return []
    candidates = [m for m in morphemes if 4 <= len(m) < len(token)]
    # best[i] = (covered, -count, sequence) for token[i:]
    best = [None] * (len(token) + 1)
    best[len(token)] = (0, 0, ())
    for start in range(len(token) - 1, -1, -1):
        options = []
        covered, neg_count, sequence = best[start + 1]
        options.append((covered, neg_count, sequence))
        for morpheme in candidates:
            if token.startswith(morpheme, start):
                rest = best[start + len(morpheme)]
                options.append((
                    rest[0] + len(morpheme),
                    rest[1] - 1,
                    (morpheme,) + rest[2],
                ))
        best[start] = max(
            options, key=lambda o: (o[0], o[1]))
        # Lexicographic tie-break among equal scores.
        top = [o for o in options
               if (o[0], o[1]) == (best[start][0], best[start][1])]
        best[start] = min(top, key=lambda o: o[2])
    covered, _, sequence = best[0]
    if not sequence or covered < 4:
        return []
    return list(sequence)


def main_act_features(package_name, main_activity_class):
    if not main_activity_class:
        return set()
    stem = main_activity_class.rsplit(".", 1)[-1]
    changed = True
    while changed:
        changed = False
        for suffix in _MAIN_SUFFIXES:
            if stem.endswith(suffix) and len(stem) > len(suffix):
                stem = stem[:-len(suffix)]
                changed = True
    if stem in _MAIN_SUFFIXES or not stem:
        return set()
    return {
        "main_act:" + token
        for token in tokens(_CAMEL.sub(r"\1 \2", stem))
    }


def row_features_v2(row, ablate=(), morphemes=None):
    """Binary feature set for one corpus row (CL-7)."""
    if morphemes is None:
        morphemes = DEFAULT_MORPHEMES
    features = set()
    package_name = row.get("packageName") or ""
    name = row.get("name") or ""
    if "pkg" not in ablate and package_name:
        for token in package_tokens(package_name):
            features.add("pkg:" + token)
            if "pkg_sub" not in ablate:
                for morpheme in split_morphemes(token, morphemes):
                    features.add("pkg_sub:" + morpheme)
    if "label" not in ablate and name:
        for token in tokens(name):
            features.add("label:" + token)
            if "pkg_sub" not in ablate:
                for morpheme in split_morphemes(token, morphemes):
                    features.add("pkg_sub:" + morpheme)
            if "char" not in ablate and \
                    not any(_is_cjk(char) for char in token):
                padded = "##" + token + "##"
                for index in range(len(padded) - 2):
                    features.add(
                        "char:" + padded[index:index + 3])
        if "cjk" not in ablate:
            features |= cjk_features(name)
    if "main_act" not in ablate:
        features |= main_act_features(
            package_name,
            row.get("mainActivityClass")
            or row.get("mainActivity"))
    if "desc" not in ablate and row.get("descriptionTokens"):
        for token in row["descriptionTokens"]:
            features.add("desc:" + token)
    elif "desc" not in ablate:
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
