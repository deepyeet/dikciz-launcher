#!/usr/bin/env python3
"""Generate the 100-case Py<->Kt tokenizer parity fixture.

Cases are synthetic strings (no real packages needed):
Latin, glued compounds, CJK, Cyrillic, Arabic,
Devanagari, Hangul, mixed script, digits, main_act
stems. Regenerate after any tokenizer change; the
Python test asserts the committed fixture is current.
"""
import json
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from tokenizer_v2 import row_features_v2  # noqa: E402

ROOT = pathlib.Path(__file__).resolve().parents[2]
FIXTURE = (
    ROOT / "app/src/testDikcizDebug/resources"
    / "tokenizer-parity-v1.json"
)

CASES = [
    ("com.example.myexpenses", "My Expenses", "com.example.myexpenses.MainActivity"),
    ("com.example.pocketcasts", "Pocket Casts", "com.example.pocketcasts.PlayerActivity"),
    ("org.sample.bankwallet", "Bank Wallet", "org.sample.bankwallet.WalletActivity"),
    ("com.example.weatherapp", "Weather", "com.example.weatherapp.ForecastActivity"),
    ("com.example.pdfreader", "PDF Reader", "com.example.pdfreader.PdfViewerActivity"),
    ("com.example.chatmessenger", "Chat Messenger", "com.example.chatmessenger.DialtactsActivity"),
    ("com.example.musicplayer", "Music Player", "com.example.musicplayer.PlayerLauncher"),
    ("com.example.photogallery", "Photo Gallery", "com.example.photogallery.GalleryActivity"),
    ("com.example.todolist", "Todo List", "com.example.todolist.Main"),
    ("com.example.fitnesscoach", "Fitness Coach", "com.example.fitnesscoach.WorkoutActivity"),
    ("jp.example.tenki", "天気予報", "jp.example.tenki.MainActivity"),
    ("jp.example.ongaku", "音楽プレーヤー", "jp.example.ongaku.PlayerActivity"),
    ("jp.example.manga", "漫画リーダー", "jp.example.manga.ReaderActivity"),
    ("cn.example.yinhang", "银行", "cn.example.yinhang.MainActivity"),
    ("cn.example.ditu", "地图导航", "cn.example.ditu.MapActivity"),
    ("cn.example.gouwu", "购物商城", "cn.example.gouwu.ShopActivity"),
    ("tw.example.xinwen", "新聞閱讀", "tw.example.xinwen.NewsActivity"),
    ("kr.example.eunhaeng", "은행 앱", "kr.example.eunhaeng.MainActivity"),
    ("kr.example.jido", "지도 길찾기", "kr.example.jido.MapActivity"),
    ("kr.example.eumak", "음악 스트리밍", "kr.example.eumak.PlayerActivity"),
    ("ru.example.bank", "Банк Онлайн", "ru.example.bank.MainActivity"),
    ("ru.example.pogoda", "Погода и карты", "ru.example.pogoda.WeatherActivity"),
    ("ru.example.muzyka", "Музыка плеер", "ru.example.muzyka.PlayerActivity"),
    ("ua.example.novyny", "Новини України", "ua.example.novyny.NewsActivity"),
    ("bg.example.vreme", "Времето днес", "bg.example.vreme.MainActivity"),
    ("sa.example.bank", "بنك الرياض", "sa.example.bank.MainActivity"),
    ("eg.example.akhbar", "أخبار اليوم", "eg.example.akhbar.NewsActivity"),
    ("ae.example.safar", "سفر وحجز فنادق", "ae.example.safar.BookingActivity"),
    ("in.example.bank", "बैंक खाता", "in.example.bank.MainActivity"),
    ("in.example.samachar", "समाचार हिंदी", "in.example.samachar.NewsActivity"),
    ("in.example.yatra", "यात्रा टिकट", "in.example.yatra.TicketActivity"),
    ("com.example.mixed", "Bank 银行 Банк", "com.example.mixed.MainActivity"),
    ("com.example.mixed2", "天気 Weather 天气", "com.example.mixed2.MainActivity"),
    ("com.example.cafe", "Café Münchën", "com.example.cafe.MainActivity"),
    ("com.example.naive", "Naïve Résumé", "com.example.naive.MainActivity"),
    ("com.example.fullwidth", "Ｗｅａｔｈｅｒ", "com.example.fullwidth.MainActivity"),
    ("com.example.digits2fa", "2FA Authenticator", "com.example.digits2fa.AuthActivity"),
    ("com.example.mp3player", "MP3 Player 360", "com.example.mp3player.PlayerActivity"),
    ("com.example.camelCaseApp", "Camel Case", "com.example.camelCaseApp.CamelMainActivity"),
    ("com.example.under_score", "Under Score", "com.example.under_score.MainActivity"),
    ("com.example.hyphen", "Hyphen-ated Name", "com.example.hyphen.MainActivity"),
    ("com.example.emoji", "Weather 🌦 Forecast", "com.example.emoji.MainActivity"),
    ("com.example.empty", "", "com.example.empty.MainActivity"),
    ("com.example.single", "A", "com.example.single.MainActivity"),
    ("com.example.stopwords", "The Free Pro App", "com.example.stopwords.MainActivity"),
    ("com.unity3d.game", "Space Game", "com.unity3d.player.UnityPlayerActivity"),
    ("org.godot.game", "Godot Game", "org.godotengine.godot.Godot"),
    ("com.example.splash", "Splashy", "com.example.splash.SplashActivity"),
    ("com.example.alias", "Alias App", "com.example.alias.HomeAlias"),
    ("com.example.nomain", "No Main", None),
    ("com.example.budgettracker", "Budget Tracker", "com.example.budgettracker.BudgetActivity"),
    ("com.example.expensetracker", "Expense Tracker", "com.example.expensetracker.MainActivity"),
    ("com.example.passwordmanager", "Password Manager", "com.example.passwordmanager.VaultActivity"),
    ("com.example.filemanager", "File Manager", "com.example.filemanager.FilesActivity"),
    ("com.example.videostream", "Video Stream", "com.example.videostream.VideoPlayerActivity"),
    ("com.example.radiostation", "Radio Station", "com.example.radiostation.RadioActivity"),
    ("com.example.newspaper", "Newspaper Daily", "com.example.newspaper.NewsActivity"),
    ("com.example.bookreader", "Book Reader", "com.example.bookreader.BookActivity"),
    ("com.example.comicviewer", "Comic Viewer", "com.example.comicviewer.ComicActivity"),
    ("com.example.trainstickets", "Train Tickets", "com.example.trainstickets.TicketActivity"),
    ("com.example.flightsearch", "Flight Search", "com.example.flightsearch.SearchActivity"),
    ("com.example.hotelbooking", "Hotel Booking", "com.example.hotelbooking.BookingActivity"),
    ("com.example.fooddelivery", "Food Delivery", "com.example.fooddelivery.OrderActivity"),
    ("com.example.groceryshop", "Grocery Shop", "com.example.groceryshop.ShopActivity"),
    ("com.example.healthtracker", "Health Tracker", "com.example.healthtracker.HealthActivity"),
    ("com.example.sleeptimer", "Sleep Timer", "com.example.sleeptimer.TimerActivity"),
    ("com.example.workoutplan", "Workout Plan", "com.example.workoutplan.WorkoutActivity"),
    ("com.example.languagelearn", "Language Learn", "com.example.languagelearn.LearnActivity"),
    ("com.example.dictionarypro", "Dictionary", "com.example.dictionarypro.DictActivity"),
    ("com.example.translator", "Translator", "com.example.translator.TranslateActivity"),
    ("com.example.calendarplus", "Calendar", "com.example.calendarplus.CalendarActivity"),
    ("com.example.notestasks", "Notes and Tasks", "com.example.notestasks.NotesActivity"),
    ("com.example.emailclient", "Email Client", "com.example.emailclient.MailActivity"),
    ("com.example.browserfast", "Fast Browser", "com.example.browserfast.BrowserActivity"),
    ("com.example.camerapro", "Camera", "com.example.camerapro.CameraActivity"),
    ("com.example.scannerqr", "QR Scanner", "com.example.scannerqr.ScanActivity"),
    ("com.example.calculator", "Calculator", "com.example.calculator.CalcActivity"),
    ("com.example.clockalarm", "Clock Alarm", "com.example.clockalarm.AlarmActivity"),
    ("com.example.compass", "Compass", "com.example.compass.CompassActivity"),
    ("com.example.flashlight", "Flashlight", "com.example.flashlight.FlashActivity"),
    ("com.example.keyboard", "Keyboard", "com.example.keyboard.KeyboardActivity"),
    ("com.example.launcher", "Launcher Home", "com.example.launcher.LauncherActivity"),
    ("com.example.smarthome", "Smart Home", "com.example.smarthome.HomeActivity"),
    ("com.example.backupcloud", "Cloud Backup", "com.example.backupcloud.BackupActivity"),
    ("com.example.vpnsecure", "VPN Secure", "com.example.vpnsecure.VpnActivity"),
    ("com.example.cryptowallet", "Crypto Wallet", "com.example.cryptowallet.WalletActivity"),
    ("com.example.investstocks", "Invest Stocks", "com.example.investstocks.InvestActivity"),
    ("com.example.shoppingmall", "Shopping Mall", "com.example.shoppingmall.MallActivity"),
    ("com.example.datingchat", "Dating Chat", "com.example.datingchat.ChatActivity"),
    ("com.example.socialfeed", "Social Feed", "com.example.socialfeed.FeedActivity"),
    ("com.example.videomeet", "Video Meet", "com.example.videomeet.MeetActivity"),
    ("com.example.podcastplayer", "Podcast Player", "com.example.podcastplayer.PlayerActivity"),
    ("com.example.audiorecorder", "Audio Recorder", "com.example.audiorecorder.RecordActivity"),
    ("com.example.imageditor", "Image Editor", "com.example.imageditor.EditorActivity"),
    ("com.example.documentviewer", "Document Viewer", "com.example.documentviewer.DocActivity"),
    ("com.example.currencyconvert", "Currency Convert", "com.example.currencyconvert.ConvertActivity"),
    ("com.example.batterysaver", "Battery Saver", "com.example.batterysaver.BatteryActivity"),
    ("com.example.remotetv", "Remote TV", "com.example.remotetv.RemoteActivity"),
    ("com.example.biketracker", "Bike Tracker", "com.example.biketracker.RideActivity"),
    ("com.example.runningcoach", "Running Coach", "com.example.runningcoach.RunActivity"),
    ("com.example.yogaplan", "Yoga Plan", "com.example.yogaplan.YogaActivity"),
    ("com.example.recipereader", "Recipe Reader", "com.example.recipereader.RecipeActivity"),
    ("com.example.marketprice", "Market Price", "com.example.marketprice.PriceActivity"),
    ("com.example.astral", "Gothic 𐍈 Letter", "com.example.astral.MainActivity"),
]


def build():
    cases = []
    for package, name, main_class in CASES:
        row = {
            "packageName": package,
            "name": name,
            "mainActivityClass": main_class,
            "permissions": ["CAMERA"],
            "summary": "offline sync",
        }
        cases.append({
            "packageName": package,
            "name": name,
            "mainActivityClass": main_class,
            "permissions": ["CAMERA"],
            "description": "offline sync",
            "features": sorted(row_features_v2(row)),
        })
    return {"version": 1, "cases": cases}


if __name__ == "__main__":
    data = build()
    assert len(data["cases"]) >= 100, len(data["cases"])
    FIXTURE.write_text(
        json.dumps(data, ensure_ascii=False, indent=1,
                   sort_keys=True) + "\n",
        encoding="utf-8")
    print(f"wrote {FIXTURE} ({len(data['cases'])} cases)")
