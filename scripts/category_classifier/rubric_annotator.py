"""Rubric keyword annotator B (CL-3).

Independent second labeler under TAXONOMY_RUBRIC.md:
name + package tokens only, blind to source categories
(Annotator A), to alias hints, and to classifier output.
Abstains when no rubric keyword fires or the top two
domains tie. Agreement with A is source-vs-rubric
consistency, not human inter-annotator agreement.
"""
import re

# Domain -> keyword stems. A token matches a stem when
# it equals the stem or starts with it (stem len >= 4);
# a glued package segment matches a stem of len >= 5
# by substring (myexpenses -> expenses).
DOMAIN_KEYWORDS = {
    "messaging": (
        "chat", "messag", "messenger", "telegram", "whatsapp", "discord", "slack", "xmpp", "irc", "sms", "texting", "imessage",
    ),
    "email": (
        "mail", "email", "inbox", "protonmail", "thunderbird",
        "k9mail", "outlook", "gmail",
    ),
    "dialer_contacts": (
        "dialer", "phone", "contacts", "caller", "call log",
        "address book",
    ),
    "video_meetings": (
        "meet", "zoom", "teams", "webex", "jitsi", "video call",
        "videocall", "conference",
    ),
    "social_feeds": (
        "social", "reddit", "mastodon", "bluesky", "instagram",
        "lemmy", "forum", "tiktok", "snapchat",
        "pinterest", "threads", "fediverse", "pixelfed",
    ),
    "dating": (
        "dating", "tinder", "bumble", "hinge", "grindr", "happn",
    ),
    "notes_tasks": (
        "note", "notes", "todo", "task", "memo", "journal",
        "diary", "checklist", "planner", "habit", "keep",
        "obsidian", "notion", "evernote", "joplin",
    ),
    "calendar": (
        "calendar", "agenda", "schedule", "appointment",
        ),
    "office_docs_pdf": (
        "pdf", "document", "docs", "office", "sheet",
        "spreadsheet", "slides", "presentation", "writer",
        "excel", "powerpoint", "scanner", ),
    "cloud_storage": (
        "cloud storage", "drive", "dropbox", "nextcloud", 
        "storage", "backup", "syncthing", ),
    "browser": (
        "browser", "chrome", "firefox", "brave", "opera",
        "vivaldi", "webview", "internet",
    ),
    "general_assistant": (
        "assistant", "chatbot", "chatgpt", "gemini", "copilot",
        "perplexity", "grok", "claude", "llm", "ai chat",
    ),
    "news": (
        "news", "newspaper", "headline", "rss", "feed reader",
        "reuters", "bbc", "cnn", "guardian",
    ),
    "books_comics": (
        "book", "ebook", "reader", "comic", "manga", "novel",
        "kindle", "audiobook", "webtoon",
    ),
    "podcasts": (
        "podcast", "podcasts", "antennapod", "podcastaddict",
    ),
    "learning_education": (
        "learn", "education", "school", "study",
        "quiz", "flashcard", "anki", "duolingo", "khan",
        "math", "photomath", "brainly", "classroom",
    ),
    "translation_reference": (
        "translat", "dictionary", "deepl", "vocabulary", "thesaurus",
    ),
    "music_streaming": (
        "music", "spotify", "tidal", "deezer", "soundcloud",
        "bandcamp", "shazam", "playlist", "audio player",
    ),
    "video_streaming": (
        "youtube", "netflix", "hulu", "twitch",
        "movie", "plex", "jellyfin", "kodi",
        "newpipe", "vimeo", "dailymotion",
    ),
    "radio_audio_rec": (
        "radio", "recorder", "voice recorder", "audio recorder",
        "dictaphone", "tuner", "fm",
    ),
    "camera": (
        "camera", "gcam", "opencamera", "selfie",
    ),
    "photo_gallery_edit": (
        "photo", "gallery", "image", "picture", "lightroom", "snapseed", "collage",
    ),
    "games_action_rpg": (
        "game", "games", "quest", "kingdom", "empire",
        "legend", "hero", "dragon", "ninja", "tycoon", "saga",
        "clash", "royale", "simulator", "adventure",
        "rpg", "shooter", "racing", "race", "action game",
        "adventure game", "strategy game", "simulation",
        "battle", "war", "zombie", "sniper", "fps",
    ),
    "games_casual_puzzle": (
        "puzzle", "sudoku", "crossword", "solitaire", "chess",
        "minesweeper", "candy", "match3", "casual", "idle",
        "clicker", "board game", "card game",
    ),
    "banking": (
        "bank", "banking", "credit union", "chase", "wellsfargo",
        "budget", "expense", "expenses", "finance",
        "money manager", "ledger", "invoice",
    ),
    "payments_wallet": (
        "pay", "payment", "wallet", "venmo", "paypal", "cash app",
        "zelle", "transfer", "remittance", "nfc pay",
    ),
    "investing_crypto": (
        "crypto", "bitcoin", "ethereum", "trading", "stocks",
        "invest", "broker", "coinbase", "binance", "monero",
        "portfolio", ),
    "retail_marketplace": (
        "shop", "shopping", "store", "market", "amazon",
        "ebay", "etsy", "retail", "deals",
        "coupon", "price",
    ),
    "groceries_deals": (
        "grocery", "groceries", "supermarket", "loyalty",
        "coupon", "voucher", "gift card", "shopping list",
        "catima", "stocard",
    ),
    "food_delivery_dining": (
        "food", "pizza", "burger", "restaurant", "delivery",
        "doordash", "grubhub", "ubereats", "recipe", "menu",
        "coffee", "sushi", "taco",
    ),
    "maps_navigation": (
        "map", "maps", "navigation", "gps", "directions",
        "osm", "openstreetmap", "compass", "route", "traffic",
        "waze",
    ),
    "transit_rideshare": (
        "transit", "bus", "train", "metro", "subway", "uber",
        "lyft", "ride", "taxi", "ticket", "passbook", "passandroid", "timetable",
        "departure",
    ),
    "flights_hotels_auto": (
        "flight", "hotel", "travel", "airline", "booking",
        "airbnb", "expedia", "kayak", "trip", "vacation",
        "rental car",
    ),
    "fitness_sports": (
        "fitness", "workout", "running", "cycling",
        "sport", "sports", "exercise", "gym", "strava",
        "step counter", "pedometer", "yoga", ),
    "medical_wellness": (
        "health", "medical", "medicine", "medication", "pill",
        "doctor", "symptom", "period", "pregnancy", "sleep",
        "meditation", "mental", "wellness", "covid",
    ),
    "password_auth": (
        "password", "authenticator", "2fa", "otp", "totp",
        "keepass", "bitwarden", "vault", "passkey", "pgp",
        "gpg", "encrypt", "keychain", "yubikey",
    ),
    "vpn_adblock": (
        "vpn", "adblock", "adguard", "proxy", "tor", "orbot",
        "firewall", "dns", "wireguard", "openvpn",
    ),
    "smart_home_hardware": (
        "smart home", "home assistant", "iot", "hue", "nest",
        "ring", "arlo", "thermostat", "light bulb", "zigbee",
        "zwave", "bluetooth device",
    ),
    "files_dev_admin": (
        "file", "files", "terminal", "ssh", "ftp", "sftp",
        "code", "editor code", "git", "server",
        "remote desktop", "termux", "shell", "archive", "zip",
        "download manager", "torrent",
    ),
    "device_tools": (
        "weather", "clock", "alarm", "calculator", "keyboard",
        "launcher", "flashlight", "battery", "widget",
        "wallpaper changer", "stopwatch", "timer", "toolbox",
        "utilities", "cleaner", "booster",
    ),
}


def _tokens(text):
    if not text:
        return []
    text = re.sub(r"([a-z])([A-Z])", r"\1 \2", text)
    text = re.sub(r"([0-9])([a-zA-Z])", r"\1 \2", text)
    text = re.sub(r"([a-zA-Z])([0-9])", r"\1 \2", text)
    return [t for t in re.split(r"[^a-z0-9]+", text.lower()) if t]


_SUFFIXES = ("", "s", "es", "ing", "er", "ers", "ed",
             "ion", "ions", "or", "ors", "y", "ies")


def _matches(token, stem):
    if token == stem:
        return True
    if not token.startswith(stem):
        return False
    return token[len(stem):] in _SUFFIXES


def annotate(package_name, name):
    """Leaf domain from name+package rubric keywords, or None."""
    name_tokens = _tokens(name)
    if len(name_tokens) > 1:
        # Glued brand names: PassAndroid -> passandroid.
        name_tokens = name_tokens + ["".join(name_tokens)]
    package_tokens = []
    for segment in (package_name or "").split("."):
        package_tokens.extend(_tokens(segment))
    segments = [s.lower() for s in (package_name or "").split(".")]
    scores = {}
    for domain, stems in DOMAIN_KEYWORDS.items():
        score = 0
        for stem in stems:
            if " " in stem:
                phrase = stem.split()
                if any(name_tokens[i:i + len(phrase)] == phrase
                       for i in range(len(name_tokens))):
                    score += 3
                continue
            if any(_matches(t, stem) for t in name_tokens):
                score += 2
            elif any(_matches(t, stem)
                     for t in package_tokens):
                score += 1
            elif len(stem) >= 6 and any(
                    seg.startswith(stem) for seg in segments):
                score += 1
        if score:
            scores[domain] = score
    if not scores or max(scores.values()) < 2:
        return None
    ranked = sorted(scores.items(), key=lambda kv: (-kv[1], kv[0]))
    if len(ranked) > 1 and ranked[0][1] == ranked[1][1]:
        return None  # tie: abstain, do not force
    return ranked[0][0]
