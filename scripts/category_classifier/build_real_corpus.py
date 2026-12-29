#!/usr/bin/env python3
"""Build the real labeled corpus for the category classifier (DW-6).

Two real sources only, no synthetic packages:

1. Every package in ``assets/search/app-aliases.json``
   (572). The 468 ``categoryHint`` values map through
   ``HINT_TO_DOMAIN`` (mirroring
   ``DikcizTaxonomy.LEGACY_HINT_TO_DOMAIN`` in Kotlin);
   the 104 unhinted packages carry the per-package audited
   labels in ``UNHINTED_LABELS`` (labelled by what the app
   does, from its package and curated alias terms); and
   ``HINT_OVERRIDES`` records the hinted packages whose
   hint is coarse or wrong at leaf-domain level (a hint is
   a search hint, not a leaf label: ``snapchat`` was
   hinted ``ai_assistant``, ``instagram`` ``photos``,
   ``grubhub`` ``shopping``). Overrides are listed
   explicitly so the audit is reviewable, never silent.

2. A capped, deterministic subset of real F-Droid packages
   from ``index-v2.json`` (downloaded separately; this
   script never fetches). A package is eligible only when
   its F-Droid categories map to exactly one leaf domain
   through ``FDROID_CATEGORY_TO_DOMAIN`` (fine categories
   only; broad ones like ``Internet``/``System``/
   ``Multimedia`` map to nothing), it is not already in
   the alias catalog, and it has an English name and
   summary. Packages whose categories span two domains
   are skipped as ambiguous rather than force-labelled.
   Selection within a domain is by stable package hash,
   capped per domain, so no domain dominates training
   and re-running on the same index reproduces the same
   corpus byte for byte.

The train/held-out split is developer-grouped: every
package from one developer prefix (first two package
segments) lands on the same side, so held-out precision
measures generalisation to unseen developers, not
memorised vendor tokens. Held-out rows are real only;
agent-generated augmentation (train script) never enters
this corpus or the split.

Nothing here ships raw description prose: F-Droid
summaries are reduced to token lists in memory and only
distilled weights / token fixtures leave the pipeline.
"""
import collections
import hashlib
import json
import pathlib
import re

ROOT = pathlib.Path(__file__).resolve().parents[2]
ALIAS_CATALOG = ROOT / "app/src/dikciz/assets/search/app-aliases.json"

# The 40 leaf domains, in DikcizAppDomain order. The
# projection hash in the model asset pins this order plus
# the Kotlin projection table.
DOMAINS = [
    "messaging", "email", "dialer_contacts", "video_meetings",
    "social_feeds", "dating", "notes_tasks", "calendar",
    "office_docs_pdf", "cloud_storage", "browser",
    "general_assistant", "news", "books_comics", "podcasts",
    "learning_education", "translation_reference",
    "music_streaming", "video_streaming", "radio_audio_rec",
    "camera", "photo_gallery_edit", "games_action_rpg",
    "games_casual_puzzle", "banking", "payments_wallet",
    "investing_crypto", "retail_marketplace",
    "groceries_deals", "food_delivery_dining",
    "maps_navigation", "transit_rideshare",
    "flights_hotels_auto", "fitness_sports",
    "medical_wellness", "password_auth", "vpn_adblock",
    "smart_home_hardware", "files_dev_admin", "device_tools",
]

# Mirror of DikcizTaxonomy.LEGACY_HINT_TO_DOMAIN (Kotlin).
# "kids" is absent on purpose: an audience, labelled
# per app in HINT_OVERRIDES.
HINT_TO_DOMAIN = {
    "adblock": "vpn_adblock",
    "ai_assistant": "general_assistant",
    "authenticator": "password_auth",
    "banking": "banking",
    "books": "books_comics",
    "browser": "browser",
    "calculator": "device_tools",
    "calendar": "calendar",
    "calls": "dialer_contacts",
    "camera": "camera",
    "clock": "device_tools",
    "cloud": "cloud_storage",
    "contacts": "dialer_contacts",
    "crypto": "investing_crypto",
    "dating": "dating",
    "dev": "files_dev_admin",
    "files": "files_dev_admin",
    "finance": "banking",
    "fitness": "fitness_sports",
    "food": "food_delivery_dining",
    "games": "games_action_rpg",
    "health": "medical_wellness",
    "investing": "investing_crypto",
    "keyboard": "device_tools",
    "launcher": "device_tools",
    "learning": "learning_education",
    "mail": "email",
    "maps": "maps_navigation",
    "messaging": "messaging",
    "music": "music_streaming",
    "news": "news",
    "notes": "notes_tasks",
    "office": "office_docs_pdf",
    "password_manager": "password_auth",
    "pdf": "office_docs_pdf",
    "photos": "photo_gallery_edit",
    "podcast": "podcasts",
    "radio": "radio_audio_rec",
    "recorder": "radio_audio_rec",
    "remote": "smart_home_hardware",
    "scanner": "device_tools",
    "security": "password_auth",
    "shopping": "retail_marketplace",
    "smart_home": "smart_home_hardware",
    "social": "social_feeds",
    "sports": "fitness_sports",
    "tasks": "notes_tasks",
    "terminal": "files_dev_admin",
    "torrent": "files_dev_admin",
    "transit": "transit_rideshare",
    "translate": "translation_reference",
    "travel": "flights_hotels_auto",
    "utilities": "device_tools",
    "video": "video_streaming",
    "vpn": "vpn_adblock",
    "weather": "device_tools",
    "work": "office_docs_pdf",
}

# Hinted packages whose hint is coarse or wrong at leaf
# level, relabelled by what the app does. Every entry is
# a deliberate audit decision; check-category-model.py
# verifies each package exists in the catalog with a hint.
HINT_OVERRIDES = {
    # ai_assistant hint, but not general assistants
    "com.grammarly.android.keyboard": "device_tools",
    "com.microblink.photomath": "learning_education",
    "com.snapchat.android": "social_feeds",
    "com.wolfram.android.alpha": "translation_reference",
    # banking hint, but payment apps
    "com.squareup.cash": "payments_wallet",
    "com.venmo": "payments_wallet",
    "com.zellepay.zelle": "payments_wallet",
    # books hint, but PDF readers
    "com.adobe.reader": "office_docs_pdf",
    "com.foxit.mobile.pdf.lite": "office_docs_pdf",
    # calendar hint, but task apps
    "com.anydo": "notes_tasks",
    "com.ticktick.task": "notes_tasks",
    # camera hint, but editor / scanners
    "com.camerasideas.instashot": "photo_gallery_edit",
    "com.intsig.camscanner": "device_tools",
    "com.microsoft.office.officelens": "device_tools",
    # dev hint, but issue tracking
    "com.atlassian.android.jira.core": "notes_tasks",
    # finance hint: investing/crypto vs personal finance
    "com.binance.dev": "investing_crypto",
    "com.coinbase.android": "investing_crypto",
    "com.etoro.openbook": "investing_crypto",
    "com.etrade.mobilepro.activity": "investing_crypto",
    "com.fidelity.android": "investing_crypto",
    "com.ibkr.gt.app": "investing_crypto",
    "com.kraken.invest.app": "investing_crypto",
    "com.robinhood.android": "investing_crypto",
    "com.schwab.mobile": "investing_crypto",
    "com.vanguard": "investing_crypto",
    "com.wealthsimple.trade": "investing_crypto",
    # food hint, but travel reviews
    "com.tripadvisor.tripadvisor": "flights_hotels_auto",
    # games hint: casual/puzzle split
    "com.king.candycrushsaga": "games_casual_puzzle",
    "com.king.candycrushsodasaga": "games_casual_puzzle",
    "com.moonactive.coinmaster": "games_casual_puzzle",
    "com.playrix.township": "games_casual_puzzle",
    "com.scopely.monopolygo": "games_casual_puzzle",
    "com.zynga.words": "games_casual_puzzle",
    # health hint: fitness trackers
    "com.fitbit.FitbitMobile": "fitness_sports",
    "com.garmin.android.apps.connectmobile": "fitness_sports",
    "com.whoop.android": "fitness_sports",
    # kids hint: labelled by purpose, never by audience
    "com.google.android.apps.kids.familylink": "device_tools",
    "com.google.android.apps.youtube.kids": "video_streaming",
    # maps hint, but rideshare / trip planning
    "com.kakao.taxi": "transit_rideshare",
    "com.rome2rio.www.rome2rio": "transit_rideshare",
    # messaging hint, but meeting apps
    "com.cisco.webex.meetings": "video_meetings",
    "com.microsoft.teams": "video_meetings",
    "com.skype.raider": "video_meetings",
    # photos hint: cloud storage and social feeds
    "com.amazon.clouddrive.photos": "cloud_storage",
    "com.dropbox.android": "cloud_storage",
    "com.instagram.android": "social_feeds",
    "com.microsoft.skydrive": "cloud_storage",
    "com.pinterest": "social_feeds",
    # remote hint: remote-desktop admin, not smart home
    "com.anydesk.anydeskandroid": "files_dev_admin",
    "com.microsoft.rdc.androidx": "files_dev_admin",
    "com.teamviewer.teamviewer.market.mobile": "files_dev_admin",
    "com.vmware.view.client.android": "files_dev_admin",
    # shopping hint: food delivery and groceries
    "com.grubhub.android": "food_delivery_dining",
    "com.instacart.client": "groceries_deals",
    # social hint, but messaging apps
    "com.facebook.orca": "messaging",
    "com.kakao.talk": "messaging",
    "com.tencent.mobileqq": "messaging",
    "com.viber.voip": "messaging",
    "jp.naver.line.android": "messaging",
    # sports hint: scores/news, not fitness
    "com.espn.score_center": "news",
    "com.fivemobile.thescore": "news",
    "com.nbaimd.gametime.nba2011": "news",
    "com.nhl.gc1112.free": "news",
    "com.sofascore.results": "news",
    # transit hint: flights/hotels
    "com.airbnb.android": "flights_hotels_auto",
    "com.booking": "flights_hotels_auto",
    "com.expedia.bookings": "flights_hotels_auto",
    "com.ryanair.cheapflights": "flights_hotels_auto",
    # translate hint: language learning
    "com.hellotalk": "learning_education",
    "com.italki.app": "learning_education",
    "net.tandem": "learning_education",
    # utilities hint: Fossify apps by purpose
    "org.fossify.camera": "camera",
    "org.fossify.messages": "messaging",
    "org.fossify.paint": "photo_gallery_edit",
    # vpn hint, but a browser
    "org.torproject.torbrowser": "browser",
    # work hint: project/task management
    "com.basecamp.bc3": "notes_tasks",
    "com.formagrid.airtable": "notes_tasks",
    "com.wrike": "notes_tasks",
}

# Audited labels for the 104 catalog packages with no
# categoryHint, by what the app does.
UNHINTED_LABELS = {
    "app.organicmaps": "maps_navigation",
    "au.com.shiftyjelly.pocketcasts": "podcasts",
    "ch.protonmail.android": "email",
    "ch.protonvpn.android": "vpn_adblock",
    "com.Slack": "messaging",
    "com.adguard.android": "vpn_adblock",
    "com.adguard.vpn": "vpn_adblock",
    "com.agilebits.onepassword": "password_auth",
    "com.aimp.player": "music_streaming",
    "com.amazon.kindle": "books_comics",
    "com.android.browser": "browser",
    "com.android.chrome": "browser",
    "com.android.settings": "device_tools",
    "com.android.vending": "retail_marketplace",
    "com.anthropic.claude": "general_assistant",
    "com.aol.mobile.aolapp": "email",
    "com.artifex.mupdf.viewer.app": "office_docs_pdf",
    "com.audible.application": "books_comics",
    "com.authy.authy": "password_auth",
    "com.beemdevelopment.aegis": "password_auth",
    "com.beeper.android": "messaging",
    "com.brave.browser": "browser",
    "com.discord": "messaging",
    "com.duolingo": "learning_education",
    "com.fsck.k9": "email",
    "com.github.android": "files_dev_admin",
    "com.google.android.GoogleCamera": "camera",
    "com.google.android.apps.authenticator2": "password_auth",
    "com.google.android.apps.bard": "general_assistant",
    "com.google.android.apps.books": "books_comics",
    "com.google.android.apps.docs": "cloud_storage",
    "com.google.android.apps.docs.editors.docs": "office_docs_pdf",
    "com.google.android.apps.docs.editors.sheets": "office_docs_pdf",
    "com.google.android.apps.fitness": "fitness_sports",
    "com.google.android.apps.googlevoice": "dialer_contacts",
    "com.google.android.apps.magazines": "news",
    "com.google.android.apps.maps": "maps_navigation",
    "com.google.android.apps.messaging": "messaging",
    "com.google.android.apps.podcasts": "podcasts",
    "com.google.android.apps.recorder": "radio_audio_rec",
    "com.google.android.apps.tachyon": "video_meetings",
    "com.google.android.apps.tasks": "notes_tasks",
    "com.google.android.apps.translate": "translation_reference",
    "com.google.android.apps.walletnfcrel": "payments_wallet",
    "com.google.android.apps.youtube.music": "music_streaming",
    "com.google.android.calculator": "device_tools",
    "com.google.android.calendar": "calendar",
    "com.google.android.contacts": "dialer_contacts",
    "com.google.android.deskclock": "device_tools",
    "com.google.android.dialer": "dialer_contacts",
    "com.google.android.gm": "email",
    "com.google.android.keep": "notes_tasks",
    "com.google.android.play.games": "games_action_rpg",
    "com.google.android.youtube": "video_streaming",
    "com.habitrpg.android.habitica": "notes_tasks",
    "com.ichi2.anki": "learning_education",
    "com.kunzisoft.keepass.free": "password_auth",
    "com.mcdonalds.app": "food_delivery_dining",
    "com.mi.globalbrowser": "browser",
    "com.netflix.mediaclient": "video_streaming",
    "com.openai.chatgpt": "general_assistant",
    "com.paypal.android.p2pmobile": "payments_wallet",
    "com.reddit.frontpage": "social_feeds",
    "com.revolut.revolut": "banking",
    "com.spotify.music": "music_streaming",
    "com.strava": "fitness_sports",
    "com.tailscale.ipn": "vpn_adblock",
    "com.tencent.mm": "messaging",
    "com.termux": "files_dev_admin",
    "com.teslacoilsw.launcher": "device_tools",
    "com.tmobile.services.nameid": "dialer_contacts",
    "com.todoist": "notes_tasks",
    "com.transferwise.android": "payments_wallet",
    "com.twofasapp": "password_auth",
    "com.waze": "maps_navigation",
    "com.whatsapp": "messaging",
    "com.wireguard.android": "vpn_adblock",
    "com.x8bit.bitwarden": "password_auth",
    "eu.faircode.email": "email",
    "im.vector.app": "messaging",
    "is.xyz.mpv": "video_streaming",
    "md.obsidian": "notes_tasks",
    "me.ash.reader": "news",
    "net.mullvad.mullvadvpn": "vpn_adblock",
    "net.openvpn.openvpn": "vpn_adblock",
    "net.osmand.plus": "maps_navigation",
    "net.superblock.pushover": "device_tools",
    "net.thunderbird.android": "email",
    "notion.id": "notes_tasks",
    "org.fdroid.fdroid": "retail_marketplace",
    "org.fossify.filemanager": "files_dev_admin",
    "org.fossify.gallery": "photo_gallery_edit",
    "org.fossify.notes": "notes_tasks",
    "org.fossify.voicerecorder": "radio_audio_rec",
    "org.joinmastodon.android": "social_feeds",
    "org.ligi.passandroid": "transit_rideshare",
    "org.mozilla.firefox": "browser",
    "org.quantumbadger.redreader": "social_feeds",
    "org.telegram.messenger": "messaging",
    "org.thoughtcrime.securesms": "messaging",
    "org.videolan.vlc": "video_streaming",
    "tv.twitch.android.app": "video_streaming",
    "us.zoom.videomeetings": "video_meetings",
    "xyz.blueskyweb.app": "social_feeds",
}

# F-Droid fine categories -> leaf domain. Broad F-Droid
# categories (Internet, System, Multimedia, Reading,
# Writing, Security, Sports & Health, Science & Education,
# Connectivity, Phone & SMS, Religion, Theming) are
# deliberately unmapped: they span several domains, and
# a package carrying only broad categories is skipped
# rather than guessed. "App Store & Updater" is a store
# (retail), like the Play Store in the alias catalog.
FDROID_CATEGORY_TO_DOMAIN = {
    "Accessibility": "device_tools",
    "Action Game": "games_action_rpg",
    "AI Chat": "general_assistant",
    "Alarm Clock": "device_tools",
    "App Manager": "device_tools",
    "App Store & Updater": "retail_marketplace",
    "Audiobook": "books_comics",
    "Battery": "device_tools",
    "Board Game": "games_casual_puzzle",
    "Browser": "browser",
    "Calculator": "device_tools",
    "Calendar & Agenda": "calendar",
    "Camera": "camera",
    "Card Game": "games_casual_puzzle",
    "Casual Game": "games_casual_puzzle",
    "Clipboard": "device_tools",
    "Clock": "device_tools",
    "Cloud Storage & File Sync": "cloud_storage",
    "Code & Forge": "files_dev_admin",
    "Contact": "dialer_contacts",
    "Development": "files_dev_admin",
    "Dice": "games_casual_puzzle",
    "Diet": "medical_wellness",
    "Digital Wellbeing": "device_tools",
    "DNS & Hosts": "vpn_adblock",
    "Download": "files_dev_admin",
    "Draw": "photo_gallery_edit",
    "Ebook Reader": "books_comics",
    "Educational Game": "learning_education",
    "Email": "email",
    "Emulator": "games_action_rpg",
    "File Encryption & Vault": "password_auth",
    "File Manager": "files_dev_admin",
    "File Transfer": "files_dev_admin",
    "Finance Manager": "banking",
    "Firewall": "vpn_adblock",
    "Flashlight": "device_tools",
    "Forum": "social_feeds",
    "Gallery": "photo_gallery_edit",
    "Graphics": "photo_gallery_edit",
    "Habit Tracker": "notes_tasks",
    "Health Manager": "medical_wellness",
    "Icon Pack": "device_tools",
    "Keyboard & IME": "device_tools",
    "Launcher": "device_tools",
    "Location Tracker & Sharer": "maps_navigation",
    "Market & Price": "investing_crypto",
    "Medication": "medical_wellness",
    "Meditation": "medical_wellness",
    "Mental Health": "medical_wellness",
    "Messaging": "messaging",
    "Navigation": "maps_navigation",
    "Network Analyzer": "files_dev_admin",
    "News": "news",
    "Note": "notes_tasks",
    "Notification": "device_tools",
    "OCR": "device_tools",
    "Party Game": "games_casual_puzzle",
    "Password & 2FA": "password_auth",
    "Platformer Game": "games_action_rpg",
    "Podcast": "podcasts",
    "Public Transport": "transit_rideshare",
    "Puzzle Game": "games_casual_puzzle",
    "Radio": "radio_audio_rec",
    "Recipe Manager": "food_delivery_dining",
    "Recorder": "radio_audio_rec",
    "Remote Access": "files_dev_admin",
    "Remote Controller": "smart_home_hardware",
    "Role-Playing Game": "games_action_rpg",
    "Schedule": "calendar",
    "Shooter Game": "games_action_rpg",
    "Shopping List": "groceries_deals",
    "Social Network": "social_feeds",
    "Speech Recognizer": "device_tools",
    "Sport Game": "games_action_rpg",
    "Stopwatch": "device_tools",
    "Strategy Game": "games_action_rpg",
    "Task": "notes_tasks",
    "Text Editor": "notes_tasks",
    "Text to Speech": "device_tools",
    "Time Tracker": "notes_tasks",
    "Timer": "device_tools",
    "Translation & Dictionary": "translation_reference",
    "Unit Convertor": "device_tools",
    "Voice & Video Chat": "video_meetings",
    "Text Encryption": "password_auth",
    "VPN & Proxy": "vpn_adblock",
    "Wallpaper": "device_tools",
    "Weather": "device_tools",
    "Word Game": "games_casual_puzzle",
    "Workout": "fitness_sports",
}


# Broad "Security" and "Wallet" are never mapped by
# category alone (D29-15). Wallet is split per package:
# crypto wallets are investing_crypto, pass/payment
# wallets are payments_wallet, and a wallet that is also
# a messenger/VPN is dropped as undecidable. Security-only
# packages enter only through this audited list (what the
# app does, from its F-Droid name/summary); everything
# else carrying only broad categories is skipped.
AUDITED_SECURITY_PACKAGES = {
    "anonvpn.anon_next.android": "vpn_adblock",
    "com.aptasystems.dicewarepasswordgenerator": "password_auth",
    "com.chesire.pushie": "password_auth",
    "com.craftxbox.yubiclip.xor": "password_auth",
    "com.ericlowry.dnstoggle": "vpn_adblock",
    "com.greenart7c3.nostrsigner": "password_auth",
    "com.lcdcode.shardquorum": "password_auth",
    "com.nfcarchiver.banana_split": "password_auth",
    "dev.forgesworn.cambium": "password_auth",
    "duress.ultimate": "password_auth",
    "info.aario.mywifipasswords": "password_auth",
    "io.privkey.keep": "password_auth",
    "net.xvello.salasana": "password_auth",
    "org.androidlabs.termuxvault": "password_auth",
    "org.bluepass4": "password_auth",
    "org.ddosolitary.okcagent": "password_auth",
    "org.ea.sqrl": "password_auth",
    "org.irmacard.cardemu": "password_auth",
    "org.keyoxide.keyoxide": "password_auth",
    "org.sufficientlysecure.keychain": "password_auth",
}

_WALLET_CRYPTO_TERMS = (
    "bitcoin", "ethereum", "crypto", "monero", "zcash",
    "lightning", "blockchain", "coin", "satoshi",
    "wallet for ton", "ecash", "sidechain", "nostr",
)
_WALLET_PAYMENT_TERMS = (
    "taler", "pass wallet", "ticket", "loyalty",
    "transit pass", "boarding pass",
)


# F-Droid "Pass Wallet" apps hold loyalty cards,
# tickets and passes; none is monetary payment by
# category alone (CL-1 rubric rule 1). Audited per
# package from name/summary; unknown Pass Wallet
# packages are ambiguous and return None below.
AUDITED_PASS_WALLET_PACKAGES = {
    "business.braid.f_wallet": "transit_rideshare",
    "co.timsmart.vouchervault": "groceries_deals",
    "com.georgeyt9769.cardabase": "groceries_deals",
    "com.sidhant.wallet": "payments_wallet",
    "dev.maartje.hetsaldo": "transit_rideshare",
    "io.github.vferries.encarte": "groceries_deals",
    "me.d3sox.pdfwallet": "transit_rideshare",
    "me.hackerchick.catima": "groceries_deals",
    "nz.eloque.foss_wallet": "transit_rideshare",
    "org.ligi.passandroid": "transit_rideshare",
}


def fdroid_domain(package, categories, name, summary):
    """Leaf domain for one F-Droid package, or None.

    Exactly one fine-category domain, with Wallet and
    broad Security resolved only by the per-package
    audit above. Ambiguous packages return None.
    """
    if package in AUDITED_SECURITY_PACKAGES:
        return AUDITED_SECURITY_PACKAGES[package]
    if "Pass Wallet" in categories:
        return AUDITED_PASS_WALLET_PACKAGES.get(package)
    domains = {
        FDROID_CATEGORY_TO_DOMAIN[category]
        for category in categories
        if category in FDROID_CATEGORY_TO_DOMAIN
    }
    if "Wallet" in categories:
        if "Messaging" in categories or                 "VPN & Proxy" in categories:
            return None
        if domains - {"investing_crypto", "payments_wallet"}:
            return None
        text = f"{package} {name} {summary}".lower()
        if any(term in text for term in _WALLET_CRYPTO_TERMS):
            return "investing_crypto"
        if any(term in text for term in _WALLET_PAYMENT_TERMS):
            return "payments_wallet"
        if domains == {"investing_crypto"}:
            return "investing_crypto"
        if domains == {"payments_wallet"}:
            return "payments_wallet"
        return None
    if len(domains) != 1:
        return None
    return domains.pop()

# Per-domain cap for the F-Droid subset (small domains
# take every eligible package). At cap 12 the subset is
# roughly 420 packages across 34 domains; dating,
# office_docs_pdf, music_streaming, video_streaming and
# flights_hotels_auto have no clean F-Droid fine category
# and are covered by the alias catalog instead.
FDROID_PER_DOMAIN_CAP = 12

SPLIT_SEED = "drawer-dw6-v1"
HELD_OUT_FRACTION = 0.25

PACKAGE_RE = re.compile(
    r"^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$"
)

# Permissions kept as manifest features. Anything else is
# too common (INTERNET, WAKE_LOCK) or too rare to learn
# from honestly.
INFORMATIVE_PERMISSIONS = {
    "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION",
    "BODY_SENSORS", "CALL_PHONE", "CAMERA", "NFC",
    "READ_CALENDAR", "READ_CONTACTS", "READ_SMS",
    "RECORD_AUDIO", "SEND_SMS", "ACTIVITY_RECOGNITION",
    "BLUETOOTH_CONNECT", "USE_BIOMETRIC",
    "FOREGROUND_SERVICE_MEDIA_PLAYBACK",
    "FOREGROUND_SERVICE_LOCATION",
    "FOREGROUND_SERVICE_CONNECTED_DEVICE",
    "FOREGROUND_SERVICE_HEALTH",
    # CL-6 (18 -> 22): mirrors DikcizAppFeatureExtractor.
    # HEALTH_CONNECT is the summary bit for any
    # android.permission.health.* request.
    "REQUEST_INSTALL_PACKAGES", "MANAGE_EXTERNAL_STORAGE",
    "BLUETOOTH_SCAN", "HEALTH_CONNECT",
}


# Mirrors DikcizClassificationContext in
# DikcizCategoryClassifierV2.kt (CL-0). Hosting and
# ccTLD-generic prefixes name a host or a commercial
# zone, not a developer, so they take three segments;
# mega-vendor prefixes say nothing about domain and
# yield no link prefix at all.
HOSTING_PREFIXES = {
    "com.github", "io.github", "com.gitlab", "io.gitlab",
    "net.sourceforge", "org.codeberg", "page.codeberg",
}
GENERIC_SECOND_SEGMENTS = {
    "com", "co", "org", "net", "gov", "edu", "ac",
    "app", "apps", "android", "mobile",
}
MEGA_VENDORS = {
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
}


def developer_prefix(package_name, mega_vendors=MEGA_VENDORS):
    """Exact mirror of Kotlin developerPrefix (CL-0).

    Returns the two-segment developer prefix, three
    segments for hosting/ccTLD-generic prefixes, or
    None for mega vendors and too-short generic names.
    Pinned by developer-prefix-vectors-v1.json.
    """
    parts = package_name.lower().split(".")
    if len(parts) < 2:
        return None
    short = ".".join(parts[:2])
    if short in mega_vendors:
        return None
    generic = (
        short in HOSTING_PREFIXES
        or parts[1] in GENERIC_SECOND_SEGMENTS
    )
    if not generic:
        return short
    if len(parts) > 3:
        return ".".join(parts[:3])
    return None


def developer_group(package_name):
    """Grouping key for splits/exclusions (CL-0).

    The link prefix where one exists. Where Kotlin
    returns None (mega vendor, short generic), grouping
    still needs a stable key that keeps one publisher
    together without collapsing unrelated hosting
    users: three segments when available, else the
    full lowercased package name.
    """
    prefix = developer_prefix(package_name)
    if prefix is not None:
        return prefix
    parts = package_name.lower().split(".")
    if len(parts) > 3:
        return ".".join(parts[:3])
    return package_name.lower()


def _stable_hash(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def load_alias_corpus(catalog_path=ALIAS_CATALOG):
    """All 572 catalog packages with audited leaf labels."""
    catalog = json.loads(
        pathlib.Path(catalog_path).read_text(encoding="utf-8")
    )
    rows = []
    for entry in catalog["entries"]:
        package = entry["packageName"]
        hint = entry.get("categoryHint")
        if package in HINT_OVERRIDES:
            domain = HINT_OVERRIDES[package]
            label_source = "alias-hint-override"
        elif hint is not None:
            if hint not in HINT_TO_DOMAIN:
                raise ValueError(
                    f"{package}: unmapped categoryHint {hint!r} "
                    "(kids must be labelled in HINT_OVERRIDES)"
                )
            domain = HINT_TO_DOMAIN[hint]
            label_source = "alias-hint"
        elif package in UNHINTED_LABELS:
            domain = UNHINTED_LABELS[package]
            label_source = "alias-unhinted-audit"
        else:
            raise ValueError(
                f"{package}: no categoryHint and no audited "
                "label in UNHINTED_LABELS"
            )
        rows.append({
            "packageName": package,
            "domain": domain,
            "source": "app-aliases",
            "labelSource": label_source,
            "name": None,
            "aliasTerms": [
                alias["term"] for alias in entry.get("aliases", [])
            ],
            "summary": None,
            "permissions": [],
            "fdroidCategories": [],
        })
    return rows


def load_fdroid_corpus(index_path, alias_packages, cap=None,
                       exclude_developers=frozenset()):
    """Capped deterministic F-Droid subset (see module doc)."""
    raw = pathlib.Path(index_path).read_bytes()
    index = json.loads(raw)
    eligible = collections.defaultdict(list)
    for package, entry in index["packages"].items():
        if package.lower() in alias_packages:
            continue
        if not PACKAGE_RE.match(package):
            continue
        if developer_group(package) in exclude_developers:
            continue
        metadata = entry.get("metadata", {})
        categories = metadata.get("categories", [])
        name = (metadata.get("name") or {}).get("en-US")
        summary = (metadata.get("summary") or {}).get("en-US")
        if not name or not summary:
            continue
        domain = fdroid_domain(package, categories, name, summary)
        if domain is None:
            continue
        permissions = []
        versions = entry.get("versions", {})
        if versions:
            # Latest version by added timestamp.
            latest = max(
                versions.values(),
                key=lambda version: version.get("added", 0),
            )
            for permission in latest.get("manifest", {}).get(
                "usesPermission", []
            ):
                name = permission.get("name", "")
                short = name.rsplit(".", 1)[-1]
                if name.startswith("android.permission.health."):
                    permissions.append("HEALTH_CONNECT")
                elif short in INFORMATIVE_PERMISSIONS:
                    permissions.append(short)
        eligible[domain].append({
            "packageName": package,
            "domain": None,  # filled below
            "source": "fdroid",
            "labelSource": ("fdroid-audit" if package in AUDITED_SECURITY_PACKAGES or "Wallet" in categories else "fdroid-category"),
            "name": name,
            "aliasTerms": [],
            "summary": summary,
            "permissions": sorted(set(permissions)),
            "fdroidCategories": categories,
            "license": metadata.get("license"),
        })
    rows = []
    for domain in sorted(eligible):
        candidates = sorted(
            eligible[domain],
            key=lambda row: _stable_hash(
                SPLIT_SEED + ":fdroid:" + row["packageName"]
            ),
        )
        for row in candidates[:FDROID_PER_DOMAIN_CAP if cap is None else cap]:
            row["domain"] = domain
            rows.append(row)
    provenance = {
        "indexSha256": hashlib.sha256(raw).hexdigest(),
        "indexBytes": len(raw),
        "eligibleByDomain": {
            domain: len(eligible[domain])
            for domain in sorted(eligible)
        },
    }
    return rows, provenance


def split_corpus(rows):
    """Developer-grouped train/held-out split.

    Groups are assigned whole. Assignment walks domains in
    a fixed order and, per domain, moves hash-ordered
    not-yet-assigned groups to held-out until that domain
    reaches the held-out fraction; a group spanning
    several domains (com.google) therefore lands on one
    side for all of them. Deterministic for a given
    corpus and seed.
    """
    by_domain = collections.defaultdict(list)
    for row in rows:
        by_domain[row["domain"]].append(row)
    group_rows = collections.defaultdict(list)
    for row in rows:
        group_rows[developer_group(row["packageName"])].append(row)
    assignment = {}
    held_out_by_domain = collections.Counter()
    for domain in DOMAINS:
        domain_rows = by_domain.get(domain, [])
        target = round(len(domain_rows) * HELD_OUT_FRACTION)
        groups = sorted(
            {developer_group(row["packageName"])
             for row in domain_rows},
            key=lambda group: _stable_hash(
                SPLIT_SEED + ":split:" + group
            ),
        )
        for group in groups:
            if held_out_by_domain[domain] >= target:
                break
            if group in assignment:
                continue
            assignment[group] = "heldOut"
            for row in group_rows[group]:
                held_out_by_domain[row["domain"]] += 1
    train, held_out = [], []
    for row in rows:
        side = assignment.get(
            developer_group(row["packageName"]), "train"
        )
        row = dict(row, split=side)
        (held_out if side == "heldOut" else train).append(row)
    return train, held_out


def build_corpus(fdroid_index_path):
    """Alias + F-Droid rows, split, with provenance counts."""
    alias_rows = load_alias_corpus()
    alias_packages = {
        row["packageName"].lower() for row in alias_rows
    }
    fdroid_rows, fdroid_provenance = load_fdroid_corpus(
        fdroid_index_path, alias_packages
    )
    rows = alias_rows + fdroid_rows
    seen = {}
    for row in rows:
        lower = row["packageName"].lower()
        if lower in seen:
            raise ValueError(
                f"duplicate package (case-insensitive): "
                f"{seen[lower]} vs {row['packageName']}"
            )
        seen[lower] = row["packageName"]
        if row["domain"] not in DOMAINS:
            raise ValueError(
                f"{row['packageName']}: bad domain {row['domain']}"
            )
    train, held_out = split_corpus(rows)
    provenance = {
        "aliasPackages": len(alias_rows),
        "fdroidPackages": len(fdroid_rows),
        "totalPackages": len(rows),
        "trainPackages": len(train),
        "heldOutPackages": len(held_out),
        "fdroid": fdroid_provenance,
        "byDomain": dict(sorted(collections.Counter(
            row["domain"] for row in rows
        ).items())),
        "heldOutByDomain": dict(sorted(collections.Counter(
            row["domain"] for row in held_out
        ).items())),
        "labelSources": dict(sorted(collections.Counter(
            row["labelSource"] for row in rows
        ).items())),
    }
    return train, held_out, provenance



LOCKED_DEVELOPERS_PATH = (
    pathlib.Path(__file__).resolve().parent
    / "locked-developers-v3.json"
)
TRAINING_FDROID_PER_DOMAIN_CAP = 36


def locked_developers():
    """Locked-test developer groups (never the rows)."""
    if not LOCKED_DEVELOPERS_PATH.is_file():
        return frozenset()
    data = json.loads(
        LOCKED_DEVELOPERS_PATH.read_text(encoding="utf-8"))
    return frozenset(data["developers"])


def build_training_corpus(fdroid_index_path):
    """Alias + expanded F-Droid training rows (D29-15).

    Locked-test developers are excluded entirely. The
    old 254-row held-out set is a regression check only
    now, so its packages may train. Also returns every
    other eligible F-Droid row (locked developers
    excluded) as popular-table candidates, audited
    encryption/password/2FA/VPN rows first.
    """
    excluded = locked_developers()
    alias_rows = [
        row for row in load_alias_corpus()
        if developer_group(row["packageName"]) not in excluded
    ]
    alias_packages = {
        row["packageName"].lower() for row in alias_rows
    }
    fdroid_rows, fdroid_provenance = load_fdroid_corpus(
        fdroid_index_path, alias_packages,
        cap=TRAINING_FDROID_PER_DOMAIN_CAP,
        exclude_developers=excluded,
    )
    all_fdroid, _ = load_fdroid_corpus(
        fdroid_index_path, alias_packages, cap=1000000,
        exclude_developers=excluded,
    )
    training_packages = {
        row["packageName"].lower()
        for row in alias_rows + fdroid_rows
    }
    candidates = [
        row for row in all_fdroid
        if row["packageName"].lower() not in training_packages
    ]

    def priority(row):
        audited = row["packageName"] in AUDITED_SECURITY_PACKAGES
        security = row["domain"] in ("password_auth", "vpn_adblock")
        return (
            0 if audited else 1 if security else 2,
            _stable_hash(
                SPLIT_SEED + ":popular:" + row["packageName"]),
        )

    candidates.sort(key=priority)
    rows = alias_rows + fdroid_rows
    seen = set()
    for row in rows:
        lower = row["packageName"].lower()
        if lower in seen:
            raise ValueError(
                "duplicate package: " + row["packageName"])
        seen.add(lower)
    provenance = {
        "aliasPackages": len(alias_rows),
        "fdroidPackages": len(fdroid_rows),
        "totalPackages": len(rows),
        "popularCandidates": len(candidates),
        "lockedDevelopersExcluded": len(excluded),
        "fdroid": fdroid_provenance,
        "byDomain": dict(sorted(collections.Counter(
            row["domain"] for row in rows).items())),
        "labelSources": dict(sorted(collections.Counter(
            row["labelSource"] for row in rows).items())),
    }
    return rows, candidates, provenance


if __name__ == "__main__":
    import sys
    if len(sys.argv) != 2:
        print(
            "usage: build_real_corpus.py <fdroid-index-v2.json>",
            file=sys.stderr,
        )
        raise SystemExit(2)
    train_rows, held_rows, info = build_corpus(sys.argv[1])
    print(json.dumps(info, indent=1, sort_keys=True))
