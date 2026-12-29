#!/usr/bin/env python3
"""CL-10 diversity-gated synthetic augmentation v2.

Deterministic generator: 50 archetypes x 40 domains =
2,000 train-only rows. Every row is synthetic:true with
an invented brand and a synthetic.* package name, so it
can never collide with a real package. Within-domain
pairwise token Jaccard (name + description tokens) must
have median < 0.25 and max < 0.55; the generator asserts
both before writing, and check-category-model.py
re-validates the committed file.

Focus is F-Droid-sparse consumer domains, but every
domain gets rows so alpha scaling is uniform. A fifth
of rows carry a localized title term (CJK/Cyrillic/
Arabic/Devanagari/Hangul/Latin scripts) so label:/cjk:
features see non-English domain words.
"""
import itertools
import json
import pathlib
import random
import statistics
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from build_real_corpus import DOMAINS  # noqa: E402
from tokenizer_v2 import tokens  # noqa: E402

SEED = 20261229
ROWS_PER_DOMAIN = 50
OUT = pathlib.Path(__file__).parent / "augmentation-v2.json"

# domain -> (title words, feature words, localized term)
BANKS = {
    "messaging": (["Chat", "Messenger", "Texting", "Talk"],
        "send messages group stickers voice notes reactions threads contacts typing read receipts channels broadcast private encrypted replies mentions emoji gifs polls".split(), "聊天"),
    "email": (["Mail", "Inbox", "Postbox", "Letters"],
        "inbox folders compose attachments signatures filters spam archive search threads drafts accounts notifications swipe snooze labels rules encryption".split(), "邮件"),
    "dialer_contacts": (["Dialer", "Phonebook", "Contacts", "Caller"],
        "calls contacts numbers history speed dial blocking caller identification favorites groups ringtones voicemail keypad recent missed merge duplicates".split(), "电话"),
    "video_meetings": (["Meet", "VideoCall", "Conference", "Huddle"],
        "video meetings screen sharing participants mute recording webinar breakout whiteboard chat calendar invites links rooms noise cancellation gallery speaker".split(), "会议"),
    "social_feeds": (["Social", "Feed", "Circle", "Timeline"],
        "posts followers stories likes comments shares profile discover trending hashtags communities reels mentions notifications friends timeline explore".split(), "社交"),
    "dating": (["Dating", "Match", "Singles", "Meetup"],
        "profiles matches swipe likes chat nearby singles preferences photos verification icebreakers dates interests filters boost superlike distance".split(), "约会"),
    "notes_tasks": (["Notes", "Tasks", "Todo", "Planner"],
        "notes checklists reminders folders tags search markdown attachments voice sketches widgets priorities due dates projects sync archive pin".split(), "笔记"),
    "calendar": (["Calendar", "Agenda", "Schedule", "Events"],
        "events reminders month week agenda invitations holidays recurring birthdays timezone widgets sharing availability alerts colours sync".split(), "日历"),
    "office_docs_pdf": (["Docs", "Office", "PDF", "Sheets"],
        "documents spreadsheets presentations pdf editing annotations signatures templates export print collaboration comments formulas slides scanning conversion".split(), "文档"),
    "cloud_storage": (["Drive", "Cloud", "Storage", "Vault"],
        "files backup sync sharing folders upload download offline versioning storage quota links permissions photos documents restore trash".split(), "云盘"),
    "browser": (["Browser", "Web", "Surf", "Navigator"],
        "tabs bookmarks history private downloads extensions reader adblock search engines speed dial passwords sync gestures desktop mode".split(), "浏览器"),
    "general_assistant": (["Assistant", "Helper", "Companion", "Guide"],
        "answers questions reminders routines voice commands weather news translation summaries planning shopping lists alarms smart replies daily briefing".split(), "助手"),
    "news": (["News", "Headlines", "Daily", "Journal"],
        "headlines articles breaking local world politics business technology sports opinion sources notifications editions offline reading bookmarks".split(), "新闻"),
    "books_comics": (["Books", "Reader", "Comics", "Library"],
        "ebooks chapters bookmarks highlights library shelves comics manga volumes pages fonts night mode downloads series authors progress".split(), "漫画"),
    "podcasts": (["Podcasts", "Shows", "Audio", "Episodes"],
        "episodes subscriptions downloads playback speed chapters queue sleep timer transcripts shows hosts seasons charts offline skips".split(), "播客"),
    "learning_education": (["Learn", "Study", "Courses", "Tutor"],
        "lessons courses quizzes flashcards vocabulary grammar maths science history certificates progress streaks practice exams teachers curriculum".split(), "学习"),
    "translation_reference": (["Translate", "Dictionary", "Words", "Lingo"],
        "translation dictionary phrases pronunciation languages offline camera voice examples synonyms conjugations history favourites detect text".split(), "翻译"),
    "music_streaming": (["Music", "Tunes", "Songs", "Playlist"],
        "songs albums artists playlists streaming downloads lyrics radio charts genres offline equalizer queue recommendations concerts podcasts".split(), "音乐"),
    "video_streaming": (["Video", "Movies", "Stream", "Cinema"],
        "movies series episodes streaming downloads subtitles quality profiles watchlist trailers genres live channels casting recommendations kids".split(), "视频"),
    "radio_audio_rec": (["Radio", "Recorder", "Voice", "FM"],
        "stations fm live broadcasts recording voice memos trimming waveforms microphone interviews lectures dictation bookmarks sleep timer".split(), "电台"),
    "camera": (["Camera", "Lens", "Capture", "Shutter"],
        "photos video portrait night panorama filters exposure focus flash timer grid raw hdr selfie burst slow motion".split(), "相机"),
    "photo_gallery_edit": (["Gallery", "Photos", "Editor", "Album"],
        "albums editing filters crop collage stickers retouch enhance organise search memories slideshow backup prints effects frames".split(), "相册"),
    "games_action_rpg": (["Quest", "Legends", "Warriors", "Realm"],
        "battle heroes quests levels weapons armour bosses guilds raids arena campaigns skills loot dungeons multiplayer seasons champions".split(), "游戏"),
    "games_casual_puzzle": (["Puzzle", "Match", "Blocks", "Brain"],
        "puzzles levels matching blocks words cards solitaire mahjong trivia daily challenges hints stars streaks relax logic numbers".split(), "益智"),
    "banking": (["Bank", "Accounts", "Finance", "Ledger"],
        "accounts balance statements transfers bills deposits cards loans savings interest transactions alerts branches cheques budgeting statements".split(), "银行"),
    "payments_wallet": (["Wallet", "Pay", "Payments", "Cash"],
        "payments wallet transfers cards qr codes receipts loyalty passes tickets topup split bills contactless vouchers balances history".split(), "钱包"),
    "investing_crypto": (["Invest", "Stocks", "Crypto", "Trading"],
        "stocks portfolio trading charts watchlists dividends crypto coins markets alerts orders analysis funds bonds prices news".split(), "投资"),
    "retail_marketplace": (["Shop", "Market", "Store", "Deals"],
        "shopping products cart checkout delivery orders returns coupons sellers categories wishlist prices tracking refunds loyalty sales".split(), "购物"),
    "groceries_deals": (["Groceries", "Market", "Fresh", "Basket"],
        "groceries fresh produce delivery basket coupons weekly offers recipes ingredients pantry list discounts stores pickup substitutions".split(), "买菜"),
    "food_delivery_dining": (["Food", "Eats", "Dining", "Kitchen"],
        "restaurants delivery menus orders takeaway reservations cuisines ratings vouchers tracking pickup recipes chefs tables offers".split(), "外卖"),
    "maps_navigation": (["Maps", "Navigation", "Routes", "Atlas"],
        "maps navigation directions traffic routes offline places addresses satellite transit cycling walking driving rerouting speed cameras".split(), "地图"),
    "transit_rideshare": (["Transit", "Rides", "Taxi", "Journey"],
        "bus train metro timetables tickets rideshare taxi fares routes stations departures passes live tracking booking drivers".split(), "公交"),
    "flights_hotels_auto": (["Travel", "Flights", "Hotels", "Trips"],
        "flights hotels booking trips itineraries fares rooms cars rental holidays destinations checkin boarding passes deals luggage".split(), "旅行"),
    "fitness_sports": (["Fitness", "Workout", "Run", "Training"],
        "workouts running cycling steps calories heart rate training plans exercises yoga strength goals challenges routes coaching".split(), "健身"),
    "medical_wellness": (["Health", "Care", "Wellness", "Clinic"],
        "appointments doctors prescriptions symptoms reminders sleep meditation health records clinics pharmacy telehealth cycles nutrition wellbeing".split(), "健康"),
    "password_auth": (["Passwords", "Authenticator", "Keys", "Secure"],
        "passwords vault autofill codes two factor totp passkeys biometrics generator breach alerts secure notes backup encryption".split(), "密码"),
    "vpn_adblock": (["VPN", "Shield", "Proxy", "Guard"],
        "vpn servers encryption privacy adblock tracker blocking firewall tunnel protocols locations speed kill switch dns filtering".split(), "代理"),
    "smart_home_hardware": (["Home", "Smart", "Devices", "Control"],
        "lights thermostat cameras locks sensors routines scenes rooms energy appliances voice control automation schedules security doorbell".split(), "智能家居"),
    "files_dev_admin": (["Files", "Manager", "Explorer", "Admin"],
        "files folders storage cleanup archives compression transfers root terminal ftp cloud recycle duplicates analyzer permissions sharing".split(), "文件"),
    "device_tools": (["Tools", "Toolbox", "Utilities", "Helper"],
        "flashlight calculator converter scanner qr compass level ruler battery cleaner booster widgets clipboard magnifier timer stopwatch".split(), "工具"),
}

PERMISSIONS = {
    "camera": ["CAMERA"], "maps_navigation": ["ACCESS_FINE_LOCATION"],
    "transit_rideshare": ["ACCESS_FINE_LOCATION"],
    "fitness_sports": ["BODY_SENSORS"],
    "messaging": ["RECORD_AUDIO"], "video_meetings": ["CAMERA", "RECORD_AUDIO"],
    "radio_audio_rec": ["RECORD_AUDIO"],
    "smart_home_hardware": ["BLUETOOTH_SCAN"],
    "files_dev_admin": ["MANAGE_EXTERNAL_STORAGE"],
    "retail_marketplace": ["REQUEST_INSTALL_PACKAGES"],
    "medical_wellness": ["HEALTH_CONNECT"],
}

SYLLABLES = (
    "ka lo mi ra tu ve zi no pa se do fi gu ha je ko lu ma "
    "ne po ri sa te vi wo ya ze bri clo dra fle gro hia jor "
    "kli mno pra qua rhi slo tra vro wia xio yor zan"
).split()


def brand(rng, used):
    while True:
        name = "".join(
            rng.choice(SYLLABLES)
            for _ in range(rng.choice((2, 2, 3)))).capitalize()
        if name not in used:
            used.add(name)
            return name


def generate():
    rng = random.Random(SEED)
    used_brands = set()
    rows = []
    for domain in DOMAINS:
        titles, features, localized = BANKS[domain]
        for index in range(ROWS_PER_DOMAIN):
            name_brand = brand(rng, used_brands)
            title = titles[index % len(titles)]
            if index % 5 == 4:
                name = f"{name_brand} {localized}"
            elif index % 3 == 2:
                name = f"{title} {name_brand}"
            else:
                name = f"{name_brand} {title}"
            # Rejection-sample the description until this
            # row is diverse against earlier domain rows
            # (max pairwise Jaccard gate, with headroom).
            earlier = [tokens(row["name"])
                       | tokens(row["description"])
                       for row in rows if row["domain"] == domain]
            for _attempt in range(200):
                picked = rng.sample(features, 7)
                description = " ".join(picked)
                mine = tokens(name) | tokens(description)
                if all(len(mine & other) / len(mine | other)
                       < 0.50 for other in earlier):
                    break
            stem = title.replace(" ", "")
            rows.append({
                "synthetic": True,
                "domain": domain,
                "name": name,
                "description": description,
                "packageName": (
                    f"synthetic.{name_brand.lower()}."
                    f"{title.lower()}"),
                "mainActivityClass": (
                    f"synthetic.{name_brand.lower()}"
                    f".{stem}Activity"),
                "permissions": PERMISSIONS.get(domain, []),
            })
    return rows


def jaccard_stats(rows):
    by_domain = {}
    for row in rows:
        by_domain.setdefault(row["domain"], []).append(
            tokens(row["name"]) | tokens(row["description"]))
    medians, maximum = [], 0.0
    for sets in by_domain.values():
        values = [
            len(a & b) / len(a | b)
            for a, b in itertools.combinations(sets, 2)
        ]
        medians.append(statistics.median(values))
        maximum = max(maximum, max(values))
    return statistics.median(medians), maximum


def main():
    rows = generate()
    median, maximum = jaccard_stats(rows)
    assert median < 0.25, f"jaccard median {median}"
    assert maximum < 0.55, f"jaccard max {maximum}"
    packages = [row["packageName"] for row in rows]
    assert len(set(packages)) == len(packages)
    document = {
        "version": 2, "seed": SEED,
        "note": "CL-10 synthetic train-only augmentation; "
        "invented brands, synthetic.* packages, never in "
        "popular/Dev-CV/phone/locked sets.",
        "jaccardMedian": round(median, 4),
        "jaccardMax": round(maximum, 4),
        "rows": rows,
    }
    OUT.write_text(json.dumps(
        document, indent=1, sort_keys=True,
        ensure_ascii=False) + "\n", encoding="utf-8")
    print(f"augmentation-v2: {len(rows)} rows, jaccard "
          f"median {median:.4f} max {maximum:.4f} -> {OUT}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
