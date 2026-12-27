package org.fossify.home.dikciz

/**
 * Published category taxonomy (0.116.0, NS-4): the 18
 * canonical categories the suggest-only classifier may
 * propose, the exact mapping of every `categoryHint` in
 * `assets/search/app-aliases.json` onto them, the Android
 * `ApplicationInfo.category` mapping, and the curated
 * lexicon. This table is the whole model: no weights, no
 * fitted probabilities, nothing learned off-device.
 * `Reading` is new in 0.116.0 (books/news/podcasts were
 * folded into Media before); the other 17 keep their
 * established titles so existing categories match by name.
 */
internal object DikcizCategoryTaxonomy {
    val CANONICAL: List<String> = listOf(
        "AI", "Auto", "Dev", "Finance", "Food", "Games",
        "Health", "Home", "Kids", "Media", "Photos",
        "Productivity", "Reading", "Security", "Shopping",
        "Social", "System", "Travel",
    )

    /** Every one of the 58 catalog hints, mapped once. */
    val ALIAS_HINT_TO_CANONICAL: Map<String, String> = mapOf(
        "adblock" to "Security",
        "ai_assistant" to "AI",
        "authenticator" to "Security",
        "banking" to "Finance",
        "books" to "Reading",
        "browser" to "Productivity",
        "calculator" to "System",
        "calendar" to "Productivity",
        "calls" to "Social",
        "camera" to "Photos",
        "clock" to "System",
        "cloud" to "Productivity",
        "contacts" to "Social",
        "crypto" to "Finance",
        "dating" to "Social",
        "dev" to "Dev",
        "files" to "Productivity",
        "finance" to "Finance",
        "fitness" to "Health",
        "food" to "Food",
        "games" to "Games",
        "health" to "Health",
        "investing" to "Finance",
        "keyboard" to "System",
        "kids" to "Kids",
        "launcher" to "System",
        "learning" to "Reading",
        "mail" to "Productivity",
        "maps" to "Travel",
        "messaging" to "Social",
        "music" to "Media",
        "news" to "Reading",
        "notes" to "Productivity",
        "office" to "Productivity",
        "password_manager" to "Security",
        "pdf" to "Productivity",
        "photos" to "Photos",
        "podcast" to "Reading",
        "radio" to "Media",
        "recorder" to "Media",
        "remote" to "Home",
        "scanner" to "System",
        "security" to "Security",
        "shopping" to "Shopping",
        "smart_home" to "Home",
        "social" to "Social",
        "sports" to "Health",
        "tasks" to "Productivity",
        "terminal" to "Dev",
        "torrent" to "Dev",
        "transit" to "Travel",
        "translate" to "Travel",
        "travel" to "Travel",
        "utilities" to "System",
        "video" to "Media",
        "vpn" to "Security",
        "weather" to "System",
        "work" to "Productivity",
    )

    /**
     * `ApplicationInfo.CATEGORY_*` (API 26+, read from the
     * manifest the app itself declares; no permission).
     * Raw values so pure logic and tests need no Android
     * constants: GAME 0, AUDIO 1, VIDEO 2, IMAGE 3,
     * SOCIAL 4, NEWS 5, MAPS 6, PRODUCTIVITY 7,
     * ACCESSIBILITY 8. UNDEFINED (-1) maps to nothing.
     */
    val ANDROID_CATEGORY_TO_CANONICAL: Map<Int, String> = mapOf(
        0 to "Games",
        1 to "Media",
        2 to "Media",
        3 to "Photos",
        4 to "Social",
        5 to "Reading",
        6 to "Travel",
        7 to "Productivity",
        8 to "System",
    )

    /** Spoken name of an Android category, for reasons. */
    val ANDROID_CATEGORY_NAMES: Map<Int, String> = mapOf(
        0 to "Games", 1 to "Audio", 2 to "Video",
        3 to "Image", 4 to "Social", 5 to "News",
        6 to "Maps", 7 to "Productivity",
        8 to "Accessibility",
    )

    /**
     * Curated label/package keywords per canonical title.
     * Brand tokens are the owner's established placements
     * (1Password is Security, Chrome is Productivity);
     * generic words live in [GENERIC_KEYWORDS] and only
     * count with a second hit.
     */
    val LEXICON: Map<String, Set<String>> = mapOf(
        "AI" to setOf(
            "ai", "gemini", "claude", "chatgpt", "gpt",
            "copilot", "perplexity", "assistant", "muse",
            "bard", "llm", "chatbot", "anthropic", "openai",
        ),
        "Auto" to setOf(
            "auto", "car", "cars", "vehicle", "driving",
            "gas", "fuel", "ev", "charging", "tesla",
            "honda", "subaru", "toyota", "obd", "dashcam",
        ),
        "Dev" to setOf(
            "dev", "developer", "code", "coding", "terminal",
            "termux", "ssh", "github", "git", "tailscale",
            "davx", "syncthing", "server", "docker", "linux",
            "shell", "console", "api", "debug", "torrent",
            "transmission", "qbittorrent",
        ),
        "Finance" to setOf(
            "bank", "banking", "wallet", "pay", "payment",
            "payments", "money", "finance", "financial",
            "invest", "investing", "stock", "stocks",
            "trading", "crypto", "bitcoin", "tax", "budget",
            "credit", "card", "loan", "insurance", "venmo",
            "paypal", "cash", "mint", "alipay", "amex",
            "progressive", "commbank", "fidelity", "schwab",
            "chase", "wells", "fargo", "citi", "robinhood",
            "coinbase",
        ),
        "Food" to setOf(
            "food", "restaurant", "restaurants", "recipe",
            "recipes", "cooking", "kitchen", "doordash",
            "grubhub", "eats", "coffee", "starbucks",
            "pizza", "delivery", "dining", "yelp", "menu",
            "meituan",
        ),
        "Games" to setOf(
            "game", "games", "gaming", "puzzle", "chess",
            "cards", "casino", "racing", "arcade", "steam",
            "xbox", "playstation", "nintendo",
        ),
        "Health" to setOf(
            "health", "fitness", "workout", "exercise",
            "running", "run", "sleep", "meditation",
            "medical", "doctor", "pharmacy", "period",
            "cycle", "weight", "steps", "strava", "fitbit",
            "myfitnesspal", "calm", "headspace", "oura",
            "therabody", "sports",
        ),
        "Home" to setOf(
            "home", "smart", "thermostat", "lights",
            "lighting", "doorbell", "lock", "locks",
            "garage", "ecobee", "nest", "ring", "hue",
            "lutron", "myq", "schlage", "unifi", "wifiman",
            "anker", "bhyve", "tile", "xfinity", "adt",
            "depstech", "soundbar", "fridge", "alexa",
            "remote",
        ),
        "Kids" to setOf(
            "kids", "kid", "children", "child", "baby",
            "family", "school", "abc", "story", "stories",
        ),
        "Media" to setOf(
            "music", "video", "videos", "movie", "movies",
            "tv", "streaming", "radio", "spotify",
            "youtube", "netflix", "hulu", "disney", "hbo",
            "twitch", "revanced", "recorder",
        ),
        "Photos" to setOf(
            "photo", "photos", "camera", "gallery", "image",
            "images", "editor", "editing", "filter",
            "filters", "snapseed",
        ),
        "Productivity" to setOf(
            "work", "office", "docs", "document",
            "documents", "spreadsheet", "sheets", "slides",
            "presentation", "email", "mail", "calendar",
            "meeting", "meetings", "zoom", "slack", "teams",
            "notion", "drive", "files", "notes", "note",
            "tasks", "todo", "productivity", "fastmail",
            "gmail", "outlook", "keep", "obsidian",
            "chrome", "browser", "firefox", "cloud", "pdf",
        ),
        "Reading" to setOf(
            "reading", "reader", "book", "books", "news",
            "newspaper", "magazine", "learning", "learn",
            "course", "courses", "study", "podcast",
            "podcasts", "rss", "manga", "comic", "comics",
            "kindle", "audible", "audiobook",
        ),
        "Security" to setOf(
            "security", "password", "passwords",
            "1password", "onepassword", "bitwarden",
            "lastpass", "dashlane", "keeper",
            "authenticator", "authy", "passkey", "passkeys",
            "vault", "vpn", "adguard", "adblock",
        ),
        "Shopping" to setOf(
            "shop", "shopping", "store", "amazon", "ebay",
            "walmart", "target", "costco", "etsy", "deal",
            "deals", "coupon", "coupons", "market",
            "marketplace", "retail", "grocery", "groceries",
            "instacart", "temu", "lowes", "homedepot",
            "harbor", "freight", "qfc", "safeway", "gasbuddy",
            "mcdonalds", "earnify", "shopper",
        ),
        "Social" to setOf(
            "social", "chat", "message", "messages",
            "messenger", "messaging", "whatsapp", "telegram", "signal",
            "facebook", "instagram", "twitter", "reddit",
            "discord", "snapchat", "tiktok", "wechat",
            "groupme", "blind", "life360", "rednote",
            "contacts", "phone", "dialer", "calls",
            "threads", "dating",
        ),
        "System" to setOf(
            "system", "tools", "tool", "utility",
            "utilities", "calculator", "clock", "alarm",
            "weather", "flashlight", "scanner", "qr",
            "settings", "backup", "cleaner", "battery",
            "pixel", "buds", "safety", "find", "device",
            "launcher", "shizuku", "ashell", "keyboard",
            "accessibility",
        ),
        "Travel" to setOf(
            "travel", "flight", "flights", "hotel",
            "hotels", "airline", "airlines", "booking",
            "trip", "trips", "airbnb", "expedia", "united",
            "delta", "american", "southwest", "alaska",
            "marriott", "hilton", "hyatt", "maps",
            "navigation", "gps", "transit", "train", "bus",
            "uber", "lyft", "rental", "kakao", "gigsky",
            "esim", "parking", "park", "paybyphone",
            "mobilex", "amaysim", "zoox", "translate",
        ),
    )

    /**
     * Keywords too broad to classify on alone: a lexicon
     * hit needs two matched tokens, a category-title hit,
     * or one non-generic (brand/distinctive) token.
     */
    val GENERIC_KEYWORDS: Set<String> = setOf(
        "ai", "auto", "car", "smart", "home", "work",
        "play", "store", "market", "card", "cash", "pay",
        "run", "cycle", "weight", "steps", "family",
        "school", "story", "stories", "remote", "cloud",
        "files", "notes", "note", "drive", "keep",
        "find", "device", "safety", "tools", "tool",
        "park", "bus", "train", "trip", "trips", "chat",
        "message", "messages", "phone", "cards", "racing",
        "editor", "editing", "filter", "filters",
        "delivery", "menu", "learn", "study", "course",
        "courses", "assistant", "security", "health",
        "sports", "gas", "ev", "api", "git", "code",
        "server", "console", "debug", "lock", "locks",
        "lights", "tile", "ring", "nest", "deal",
        "deals", "shopper", "american", "delta",
        "united", "alaska", "booking", "rental",
    )
}
