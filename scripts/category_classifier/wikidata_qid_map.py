"""Wikidata type-label -> leaf domain mapping (CL-2).

Annotator A for S2 rows: deterministic mapping from
Wikidata P31/P366/P136 English type labels to the 40
leaf domains, under TAXONOMY_RUBRIC.md. Generic labels
("mobile app", "software", "video game" with no genre)
map to nothing: a bucket guess is not a leaf label.
When mapped labels span two Purpose buckets the row is
ambiguous and returns None rather than force-labeling.
"""

# Exact type labels. Game genres are handled by suffix
# rules below; everything else must match exactly.
TYPE_LABEL_TO_DOMAIN = {
    # Communication
    "instant messaging client": "messaging",
    "instant messaging": "messaging",
    "online chat": "messaging",
    "email client": "email",
    "email hosting service": "email",
    "video conference": "video_meetings",
    "videotelephony": "video_meetings",
    "Voice over IP": "video_meetings",
    # Social
    "social networking service": "social_feeds",
    "social media app": "social_feeds",
    "social media": "social_feeds",
    "online community": "social_feeds",
    "microblogging": "social_feeds",
    "dating app": "dating",
    "online dating": "dating",
    "dating": "dating",
    # Productivity
    "note-taking software": "notes_tasks",
    "note-taking": "notes_tasks",
    "project management": "notes_tasks",
    "digital calendar": "calendar",
    "office suite": "office_docs_pdf",
    "cloud storage": "cloud_storage",
    "cloud storage app": "cloud_storage",
    "file-hosting service": "cloud_storage",
    "file-hosting service app": "cloud_storage",
    "file synchronization": "cloud_storage",
    "file synchronisation software": "cloud_storage",
    "web browser": "browser",
    "mobile browser": "browser",
    "chatbot": "general_assistant",
    # Reading & Learning
    "online newspaper": "news",
    "news website": "news",
    "digital library": "books_comics",
    "e-book reader software": "books_comics",
    "webcomic website": "books_comics",
    "web comic distribution app": "books_comics",
    "comic book reader": "books_comics",
    "podcast directory": "podcasts",
    "educational software": "learning_education",
    "educational technology": "learning_education",
    "language education": "learning_education",
    "test preparation": "learning_education",
    "spaced repetition": "learning_education",
    "online dictionary": "translation_reference",
    "dictionary software": "translation_reference",
    "machine translation software": "translation_reference",
    "machine translation": "translation_reference",
    # Media
    "music streaming service": "music_streaming",
    "music streaming service app": "music_streaming",
    "online music store": "music_streaming",
    "video streaming service": "video_streaming",
    "video streaming service app": "video_streaming",
    "video on demand": "video_streaming",
    "online video platform": "video_streaming",
    "over-the-top media service": "video_streaming",
    "streaming service": "video_streaming",
    "streaming media": "video_streaming",
    "Internet television": "video_streaming",
    "television channel": "video_streaming",
    "radio station": "radio_audio_rec",
    "audio player software": "radio_audio_rec",
    "media player software": "radio_audio_rec",
    # Photos & Camera
    "image editing": "photo_gallery_edit",
    "video editing": "photo_gallery_edit",
    "photography": "camera",
    # Finance
    "bank": "banking",
    "personal finance": "banking",
    "payment system": "payments_wallet",
    "e-commerce payment system": "payments_wallet",
    "mobile payment": "payments_wallet",
    "online payment": "payments_wallet",
    "digital wallet": "payments_wallet",
    "online wallet": "payments_wallet",
    "cryptocurrency exchange": "investing_crypto",
    "cryptocurrency wallet": "investing_crypto",
    # Shopping / Food
    "online marketplace": "retail_marketplace",
    "online shop": "retail_marketplace",
    "online shopping": "retail_marketplace",
    "comparison shopping website": "retail_marketplace",
    "shopping": "retail_marketplace",
    "retail chain": "retail_marketplace",
    "food delivery": "food_delivery_dining",
    "online food ordering": "food_delivery_dining",
    "delivery app": "food_delivery_dining",
    "fast food restaurant chain": "food_delivery_dining",
    "restaurant chain": "food_delivery_dining",
    # Travel & Transit
    "OpenStreetMap editor software": "maps_navigation",
    "map visualization": "maps_navigation",
    "collaborative mapping": "maps_navigation",
    "web mapping": "maps_navigation",
    "digital map": "maps_navigation",
    "automotive navigation system": "maps_navigation",
    "GPS navigation software": "maps_navigation",
    "ridesharing company": "transit_rideshare",
    "public transit monitoring service": "transit_rideshare",
    "travel website": "flights_hotels_auto",
    "online travel agency": "flights_hotels_auto",
    "travel agency": "flights_hotels_auto",
    "hotel booking website": "flights_hotels_auto",
    "airline": "flights_hotels_auto",
    # Health & Fitness
    "fitness app": "fitness_sports",
    "calorie tracking application": "fitness_sports",
    "physical fitness": "fitness_sports",
    "health app": "medical_wellness",
    "medical software": "medical_wellness",
    "contact tracing": "medical_wellness",
    # Security & Privacy
    "password manager": "password_auth",
    "two-factor authentication": "password_auth",
    "virtual private network service": "vpn_adblock",
    "virtual private network": "vpn_adblock",
    "Internet censorship circumvention": "vpn_adblock",
    "ad blocker": "vpn_adblock",
    "firewall": "vpn_adblock",
    # Utilities & Control
    "file manager": "files_dev_admin",
    "file viewer": "files_dev_admin",
    "file converter": "files_dev_admin",
    "file archiver": "files_dev_admin",
    "remote desktop software": "files_dev_admin",
    "weather forecasting": "device_tools",
    "weather forecasting website": "device_tools",
    "search engine": "device_tools",
}

# Game genre suffixes: casual/puzzle family vs the rest.
_CASUAL_GAME_MARKERS = (
    "casual", "puzzle", "hidden object", "match-three",
    "tile-matching", "board", "card", "word", "trivia",
    "party", "clicker", "idle",
)


def _game_domain(label):
    lowered = label.lower()
    if "game" not in lowered:
        return None
    if lowered in ("video game", "mobile game", "game"):
        return None  # generic: bucket known, leaf not
    if "dating sim" in lowered or "visual novel" in lowered:
        return "games_casual_puzzle"
    if any(marker in lowered for marker in _CASUAL_GAME_MARKERS):
        return "games_casual_puzzle"
    return "games_action_rpg"


# Within one bucket, prefer the more specific leaf when
# several mapped labels agree on the bucket.
_LEAF_PRIORITY = [
    "dating", "social_feeds", "video_meetings", "messaging",
    "email", "general_assistant", "browser", "cloud_storage",
    "office_docs_pdf", "calendar", "notes_tasks",
    "translation_reference", "learning_education", "podcasts",
    "books_comics", "news", "radio_audio_rec",
    "music_streaming", "video_streaming", "camera",
    "photo_gallery_edit", "investing_crypto",
    "payments_wallet", "banking", "groceries_deals",
    "retail_marketplace", "food_delivery_dining",
    "flights_hotels_auto", "transit_rideshare",
    "maps_navigation", "medical_wellness", "fitness_sports",
    "vpn_adblock", "password_auth", "smart_home_hardware",
    "files_dev_admin", "device_tools", "games_casual_puzzle",
    "games_action_rpg", "dialer_contacts",
]


def domain_for_type_labels(labels, purpose_projection):
    """Leaf domain for Wikidata type labels, or None.

    None means ambiguous or unmapped; callers must not
    force a label. purpose_projection maps leaf domain
    to Purpose bucket (train_category_classifier).
    """
    domains = set()
    for label in labels:
        domain = TYPE_LABEL_TO_DOMAIN.get(label)
        if domain is None:
            domain = _game_domain(label)
        if domain is not None:
            domains.add(domain)
    if not domains:
        return None
    buckets = {purpose_projection[d] for d in domains}
    if len(buckets) != 1:
        return None
    for leaf in _LEAF_PRIORITY:
        if leaf in domains:
            return leaf
    return sorted(domains)[0]
